package lt.dotask.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.time.temporal.ChronoUnit.MINUTES;
import static lt.dotask.domain.PlanningSettings.STEP_MINUTES;
import static lt.dotask.domain.PlanningSettings.ZONE;

/** Iš galutinio rezultato iš naujo suskaičiuoja minutes ir patikrina, ar grafiką galima išsaugoti. */
final class PlanResultValidator {
    private PlanResultValidator() { }

    static void validate(List<Task> tasks, List<TimeWindow> windows, TimeWindow horizon,
                         PlanningSettings settings, PlanResult result) {
        Map<Long, Task> byId = new HashMap<>();
        tasks.forEach(task -> byId.put(task.id(), task));
        Map<Long, Long> scheduled = validateSessions(result.sessions(), byId, windows, horizon, settings);
        validateBalances(result.unscheduled(), byId, scheduled);
    }

    private static Map<Long, Long> validateSessions(List<Session> sessions, Map<Long, Task> byId,
                                                     List<TimeWindow> windows, TimeWindow horizon,
                                                     PlanningSettings settings) {
        Map<Long, Long> scheduled = new HashMap<>();
        Map<LocalDate, Long> daily = new HashMap<>();
        Session previous = null;
        int windowIndex = 0;
        for (Session session : sessions) {
            // Abu sąrašai chronologiniai. Praėjusio intervalo kitai sesijai tikrinti nebereikia.
            while (windowIndex < windows.size() && !windows.get(windowIndex).end().isAfter(session.start())) {
                windowIndex++;
            }
            validateSession(session, byId.get(session.taskId()), horizon, settings);
            check(windowIndex < windows.size() && windows.get(windowIndex).contains(session),
                    "Sesija nepatenka į dienos prieinamumą.");
            if (previous != null) {
                check(!session.start().isBefore(previous.end().plus(settings.breakMinutes(), MINUTES)),
                        "Sesijos persidengia arba neišlaikyta pertrauka.");
            }
            scheduled.merge(session.taskId(), (long) session.minutes(), Long::sum);
            daily.merge(session.start().atZone(ZONE).toLocalDate(), (long) session.minutes(), Long::sum);
            previous = session;
        }
        check(daily.values().stream().allMatch(minutes -> minutes <= settings.dailyLimitMinutes()),
                "Viršytas dienos darbo limitas.");
        return scheduled;
    }

    private static void validateSession(Session session, Task task, TimeWindow horizon, PlanningSettings settings) {
        check(task != null && !task.done(), "Sesija nurodo netinkamą užduotį.");
        long seconds = Duration.between(session.start(), session.end()).getSeconds();
        check(seconds > 0 && seconds % (60 * STEP_MINUTES) == 0
                        && session.start().getNano() == 0 && session.end().getNano() == 0,
                "Sesijos trukmė neatitinka 15 minučių ribos.");
        check(TimeWindow.roundUp(session.start()).equals(session.start()), "Sesijos pradžia neatitinka 15 minučių ribos.");
        check(horizon.contains(session), "Sesija už planavimo laikotarpio.");
        check(!session.end().isAfter(task.deadline()), "Sesija viršija terminą.");
        check(session.minutes() <= settings.sessionMaxMinutes(), "Sesija viršija maksimumą.");
    }

    private static void validateBalances(List<Unscheduled> balances, Map<Long, Task> byId, Map<Long, Long> scheduled) {
        Map<Long, Integer> unscheduled = new HashMap<>();
        for (Unscheduled entry : balances) {
            Task task = byId.get(entry.taskId());
            check(task != null && !task.done(), "Likutis nurodo netinkamą užduotį.");
            check(entry.minutes() >= 0 && entry.minutes() % STEP_MINUTES == 0, "Netinkamas nesuplanuotas likutis.");
            check(unscheduled.put(entry.taskId(), entry.minutes()) == null, "Pasikartojantis užduoties likutis.");
            check(entry.minutes() == 0 || !entry.reasons().isEmpty(), "Trūksta likučio paaiškinimo.");
        }
        for (Task task : byId.values()) {
            if (task.done()) {
                continue;
            }
            check(unscheduled.containsKey(task.id()), "Trūksta užduoties likučio.");
            check(scheduled.getOrDefault(task.id(), 0L) + unscheduled.get(task.id()) == task.remainingMinutes(),
                    "Nesutampa užduoties minučių suma.");
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new IllegalStateException("Neteisingas planavimo rezultatas: " + message);
        }
    }
}
