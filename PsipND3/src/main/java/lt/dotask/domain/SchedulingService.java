package lt.dotask.domain;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static lt.dotask.domain.PlanningSettings.STEP_MINUTES;
import static lt.dotask.domain.PlanningSettings.ZONE;

/** Grynas Java planuoklis: tikrina įvestį ir godžiai skirsto laiką be HTTP, Spring ar duomenų bazės. */
public class SchedulingService {
    public static final String TIME_SHORTAGE = "Pagal pasirinktą eilę trūksta tinkamo prieinamumo iki termino; įtaką gali turėti pertraukos ir kiti apribojimai.";
    public static final String DAILY_LIMIT = "Pasiektas dienos darbo limitas bent vieną tinkamą dieną.";
    public static final String HORIZON_LIMIT = "Planavimo laikotarpis baigiasi anksčiau negu užduoties terminas.";
    public static final String ELAPSED_DEADLINE = "Terminas jau praėjo arba sutampa su planavimo pradžia; teigiamo darbo laiko neliko.";

    private final Comparator<Task> taskOrder;

    public SchedulingService() {
        this(TaskComparators.deadlineFirst());
    }

    public SchedulingService(Comparator<Task> taskOrder) {
        this.taskOrder = Objects.requireNonNull(taskOrder);
    }

    /** Vienam skaičiavimui sukuriamas atskiras kalendorius, bendras visoms jo užduotims. */
    public PlanResult calculate(List<Task> tasks, List<Availability> availability,
                                Instant planningStart, int horizonDays, PlanningSettings settings) {
        validateInput(tasks, availability, planningStart, horizonDays, settings);
        Instant start = TimeWindow.roundUp(planningStart);
        Instant end = start.atZone(ZONE).plusDays(horizonDays).toInstant();
        TimeWindow horizon = new TimeWindow(start, end);
        List<TimeWindow> windows = TimeWindow.dailyWindows(availability, horizon);
        PlanningCalendar calendar = new PlanningCalendar(windows, settings);

        List<Task> ordered = tasks.stream().filter(task -> !task.done()).sorted(taskOrder).toList();
        List<Unscheduled> balances = new ArrayList<>();
        for (Task task : ordered) {
            balances.add(scheduleTask(task, planningStart, end, calendar));
        }

        // Sesijų eilė skirta grafikui, o likučių eilė pagal ID išlieka stabili keičiantis prioritetams.
        balances.sort(Comparator.comparingLong(Unscheduled::taskId));
        PlanResult result = new PlanResult(calendar.sessions(), balances);
        PlanResultValidator.validate(tasks, windows, horizon, settings, result);
        return result;
    }

    private Unscheduled scheduleTask(Task task, Instant planningStart, Instant horizonEnd, PlanningCalendar calendar) {
        int remaining = task.remainingMinutes();
        // Pradelstą terminą lyginame su įvesta pradžia. Apvalinimas lemia tik pirmą galimą darbo laiką.
        if (!task.deadline().isAfter(planningStart)) {
            return new Unscheduled(task.id(), remaining, List.of(ELAPSED_DEADLINE));
        }

        while (remaining > 0) {
            int booked = calendar.bookNextGap(task, remaining);
            if (booked == 0) {
                break;
            }
            remaining -= booked;
        }
        if (remaining == 0) {
            return new Unscheduled(task.id(), 0, List.of());
        }
        return new Unscheduled(task.id(), remaining, shortageReasons(task.deadline(), horizonEnd, calendar));
    }

    private List<String> shortageReasons(Instant deadline, Instant horizonEnd, PlanningCalendar calendar) {
        List<String> reasons = new ArrayList<>();
        reasons.add(TIME_SHORTAGE);
        if (calendar.reachedDailyLimitBefore(deadline)) {
            reasons.add(DAILY_LIMIT);
        }
        if (deadline.isAfter(horizonEnd)) {
            reasons.add(HORIZON_LIMIT);
        }
        return reasons;
    }

    /** Tas pačias užduoties taisykles taikome ir redagavimui, ir iš bazės gautai planavimo įvesčiai. */
    public static void validateTask(Task task) {
        require(task != null, "Užduotis: privaloma pateikti reikšmę.");
        require(task.id() > 0, "Užduoties ID: turi būti teigiamas.");
        require(task.title() != null && !task.title().isBlank(), "Pavadinimas: privalomas.");
        require(task.title().length() <= 200, "Pavadinimas: daugiausia 200 simbolių.");
        validateTime(task.deadline(), "Terminas");
        require(task.priority() != null, "Prioritetas: pasirinkite LOW, MEDIUM arba HIGH.");
        if (task.done()) {
            // Atliktas darbas neplanuojamas, todėl jam leidžiama ir nulinė likusi trukmė.
            require(task.remainingMinutes() >= 0 && task.remainingMinutes() % STEP_MINUTES == 0,
                    "Likusi trukmė: atliktai užduočiai galima 0 arba neneigiamas 15 minučių kartotinis.");
        } else {
            positiveQuarter(task.remainingMinutes(), "Likusi trukmė");
        }
    }

    public static void validateAvailability(Availability availability) {
        require(availability != null, "Prieinamumas: privaloma pateikti intervalą.");
        require(availability.id() > 0, "Prieinamumo ID: turi būti teigiamas.");
        validateTime(availability.start(), "Prieinamumo pradžia");
        validateTime(availability.end(), "Prieinamumo pabaiga");
        require(availability.start().isBefore(availability.end()),
                "Prieinamumo pabaiga: turi būti vėlesnė už pradžią.");
    }

    /** Prieš skaičiavimą tikrina dydžio ribas, nustatymus ir visų įrašų tinkamumą. */
    private static void validateInput(List<Task> tasks, List<Availability> availability,
                                      Instant start, int horizonDays, PlanningSettings settings) {
        require(tasks != null, "Užduotys: privalomas sąrašas.");
        require(tasks.size() <= 1000, "Užduotys: vienu skaičiavimu galima daugiausia 1000 užduočių.");
        require(availability != null, "Prieinamumas: privalomas sąrašas.");
        require(horizonDays >= 1 && horizonDays <= 30, "Laikotarpis: turi būti nuo 1 iki 30 dienų.");
        validateTime(start, "Planavimo pradžia");
        validateSettings(settings);
        Set<Long> taskIds = new HashSet<>();
        for (Task task : tasks) {
            validateTask(task);
            require(taskIds.add(task.id()), "Užduoties ID: sąraše negali kartotis.");
        }
        Set<Long> availabilityIds = new HashSet<>();
        for (Availability interval : availability) {
            validateAvailability(interval);
            require(availabilityIds.add(interval.id()), "Prieinamumo ID: sąraše negali kartotis.");
        }
    }

    public static void validateSettings(PlanningSettings settings) {
        require(settings != null, "Nustatymai: privalomi.");
        positiveQuarter(settings.sessionMaxMinutes(), "Sesijos maksimumas");
        positiveQuarter(settings.dailyLimitMinutes(), "Dienos limitas");
        require(settings.breakMinutes() >= 0 && settings.breakMinutes() % STEP_MINUTES == 0,
                "Pertrauka: turi būti neneigiamas 15 minučių kartotinis.");
    }

    private static void validateTime(Instant time, String field) {
        require(time != null, field + ": data ir laikas privalomi.");
        try {
            int year = time.atZone(ZONE).getYear();
            require(year >= 1900 && year <= 9998, field + ": palaikomi metai nuo 1900 iki 9998.");
        } catch (DateTimeException exception) {
            throw new ValidationException(field + ": netinkama data arba laikas.");
        }
    }

    private static void positiveQuarter(int minutes, String field) {
        require(minutes > 0 && minutes % STEP_MINUTES == 0, field + ": turi būti teigiamas 15 minučių kartotinis.");
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new ValidationException(message);
        }
    }
}
