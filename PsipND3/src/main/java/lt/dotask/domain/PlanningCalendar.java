package lt.dotask.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import static java.time.temporal.ChronoUnit.MINUTES;
import static lt.dotask.domain.PlanningSettings.STEP_MINUTES;
import static lt.dotask.domain.PlanningSettings.ZONE;

/** Vieno plano laisvi tarpai, užimtos sesijos ir kiekvienos Vilniaus dienos darbo likutis. */
final class PlanningCalendar {
    private final PlanningSettings settings;
    // Raktas yra tarpo pradžia, reikšmė - pabaiga. Visi tarpai talpina bent vieną darbo žingsnį.
    private final NavigableMap<Instant, Instant> free = new TreeMap<>();
    private final Map<LocalDate, DayBudget> days = new HashMap<>();
    private final List<Session> sessions = new ArrayList<>();

    PlanningCalendar(List<TimeWindow> dailyWindows, PlanningSettings settings) {
        this.settings = settings;
        for (TimeWindow window : dailyWindows) {
            LocalDate date = window.start().atZone(ZONE).toLocalDate();
            days.computeIfAbsent(date, key -> new DayBudget(window.start(), settings.dailyLimitMinutes()));
            addFreeTime(window.start(), window.end());
        }
    }

    /** Vienos užduoties sesijos tame pačiame tarpe dalijasi dienos biudžetu ir viena pradine laiko riba. */
    int bookNextGap(Task task, int remaining) {
        var gap = free.firstEntry();
        if (gap == null || !gap.getKey().isBefore(task.deadline())) {
            return 0;
        }
        Instant cursor = TimeWindow.roundUp(gap.getKey());
        Instant end = TimeWindow.earlier(gap.getValue(), task.deadline());
        DayBudget day = days.get(gap.getKey().atZone(ZONE).toLocalDate());
        int booked = 0;
        while (booked < remaining && day.minutesLeft > 0 && cursor.isBefore(end)) {
            int minutes = sessionMinutes(remaining - booked, day.minutesLeft, cursor, end);
            if (minutes == 0) {
                break;
            }
            Instant sessionEnd = cursor.plus(minutes, MINUTES);
            reserve(new Session(task.id(), cursor, sessionEnd));
            booked += minutes;
            // Nuo pirmos suapvalintos pradžios darbo ir pertraukos trukmę skaičiuojame praėjusiomis minutėmis.
            cursor = sessionEnd.plus(settings.breakMinutes(), MINUTES);
        }
        return booked;
    }

    private int sessionMinutes(int remaining, int dailyRemaining, Instant start, Instant end) {
        int available = (int) Duration.between(start, end).toMinutes(); // tarpas telpa vienoje vietinėje dienoje
        int workLimit = Math.min(remaining, settings.sessionMaxMinutes());
        int minutes = Math.min(workLimit, Math.min(available, dailyRemaining));
        return minutes - minutes % STEP_MINUTES;
    }

    void reserve(Session session) {
        sessions.add(session);
        // Rezervuojamos abi pertraukos pusės, net kai jos siekia kitą intervalą ar kitą dieną.
        block(session.start().minus(settings.breakMinutes(), MINUTES), session.end().plus(settings.breakMinutes(), MINUTES));

        LocalDate date = session.start().atZone(ZONE).toLocalDate();
        DayBudget day = days.get(date);
        day.minutesLeft -= session.minutes();
        if (day.minutesLeft == 0) {
            Instant midnight = date.plusDays(1).atStartOfDay(ZONE).toInstant();
            block(day.firstAvailability, midnight);
        }
    }

    private void block(Instant start, Instant end) {
        // Pirmas kertamas tarpas gali prasidėti dar prieš start. Toliau liečiame tik susikertančius tarpus.
        var gap = free.floorEntry(start);
        if (gap == null || !gap.getValue().isAfter(start)) {
            gap = free.ceilingEntry(start);
        }
        while (gap != null && gap.getKey().isBefore(end)) {
            Instant gapStart = gap.getKey();
            Instant gapEnd = free.remove(gapStart);
            addFreeTime(gapStart, start);
            addFreeTime(end, gapEnd);
            gap = free.ceilingEntry(start);
        }
    }

    private void addFreeTime(Instant start, Instant end) {
        if (!start.isBefore(end)) {
            return;
        }
        Instant aligned = TimeWindow.roundUp(start);
        if (Duration.between(aligned, end).toMinutes() >= STEP_MINUTES) {
            // Saugome tikrą pradžią: vėlesnė pertrauka gali ją pastumti prieš kitą apvalinimą.
            free.put(start, end);
        }
    }

    boolean reachedDailyLimitBefore(Instant deadline) {
        // Išnaudotą dieną pašalinome iš laisvo laiko, bet jos reikia aiškinant nesuplanuotą likutį.
        return days.values().stream().anyMatch(day -> day.minutesLeft == 0 && day.firstAvailability.isBefore(deadline));
    }

    List<Session> sessions() {
        return sessions.stream().sorted(Comparator.comparing(Session::start).thenComparingLong(Session::taskId)).toList();
    }

    private static final class DayBudget {
        private final Instant firstAvailability;
        private int minutesLeft;

        private DayBudget(Instant firstAvailability, int minutesLeft) {
            this.firstAvailability = firstAvailability;
            this.minutesLeft = minutesLeft;
        }
    }
}
