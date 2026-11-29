package lt.dotask.domain;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static lt.dotask.domain.Priority.*;
import static org.junit.jupiter.api.Assertions.*;

/** Be Spring ir bazės lygina tikslų algoritmo rezultatą su fiksuotais pavyzdžiais bei ribiniais atvejais. */
class SchedulingServiceTest {
    private static final long JAVA_LAB_ID = 1;
    private static final long UX_REPORT_ID = 2;
    private static final int DEMO_DAYS = 3;
    private static final Instant DEMO_START = octoberTime("05T18:00");

    private final SchedulingService scheduler = new SchedulingService(TaskComparators.deadlineFirst());
    private final PlanningSettings settings = PlanningSettings.defaults();

    @Test
    void baseExampleMatchesAllFourSessionsAndSharedDailyLimit() {
        List<Task> tasks = baseTasks();

        PlanResult result = plan(tasks, baseAvailability());

        // B terminas ankstesnis. Po jos 120 min. pirmai dienai lieka tik 60 bendro limito minučių.
        assertSessions(result,
                session(UX_REPORT_ID, "05T18:00", "05T20:00"),
                session(JAVA_LAB_ID, "05T20:15", "05T21:15"),
                session(JAVA_LAB_ID, "06T18:00", "06T20:00"),
                session(JAVA_LAB_ID, "06T20:15", "06T21:15"));
        assertEquals(List.of(120, 60, 120, 60), result.sessions().stream().map(Session::minutes).toList());
        assertEquals(List.of(
                new Unscheduled(JAVA_LAB_ID, 0, List.of()),
                new Unscheduled(UX_REPORT_ID, 0, List.of())), result.unscheduled());
        assertEquals(240, scheduledMinutesFor(result, JAVA_LAB_ID));
        assertEquals(120, scheduledMinutesFor(result, UX_REPORT_ID));
        assertEquals(baseTasks(), tasks, "Planavimas nekeičia likusio darbo ar būsenos.");
    }

    @Test
    void equalDeadlinesUseHigherPriorityAndPreserveBreak() {
        PlanResult result = plan(List.of(task(1, 60, MEDIUM, "05T20:15"), task(2, 60, HIGH, "05T20:15")),
                List.of(availability(1, "05T18:00", "05T20:15")));
        assertSessions(result,
                session(2, "05T18:00", "05T19:00"),
                session(1, "05T19:15", "05T20:15"));
        assertEquals(List.of(0, 0), result.unscheduled().stream().map(Unscheduled::minutes).toList());
    }

    @Test
    void shortageLeavesExactly120Minutes() {
        PlanResult result = plan(List.of(task(1, 240, HIGH, "05T20:00")),
                List.of(availability(1, "05T18:00", "05T20:00")));
        assertSessions(result, session(1, "05T18:00", "05T20:00"));
        assertEquals(new Unscheduled(1, 120, List.of(SchedulingService.TIME_SHORTAGE)), result.unscheduled().getFirst());
    }

    @Test
    void dailyLimitLeavesExactly60Minutes() {
        PlanResult result = plan(List.of(task(1, 240, HIGH, "05T22:30")),
                List.of(availability(1, "05T18:00", "05T22:30")));
        assertSessions(result,
                session(1, "05T18:00", "05T20:00"),
                session(1, "05T20:15", "05T21:15"));
        assertEquals(60, result.unscheduled().getFirst().minutes());
        assertTrue(result.unscheduled().getFirst().reasons().contains(SchedulingService.DAILY_LIMIT));
        assertEquals(180, scheduledMinutesFor(result, 1));
    }

    @ParameterizedTest
    @ValueSource(ints = {-15, 0, 14, 16})
    void rejectsInvalidUnfinishedMinutes(int minutes) {
        ValidationException exception = assertThrows(ValidationException.class,
                () -> plan(List.of(task(1, minutes, HIGH, "05T20:00")), baseAvailability()));
        assertTrue(exception.getMessage().startsWith("Likusi trukmė:"));
    }

    @Test
    void removingSecondDayLeaves180MinutesForA() {
        PlanResult result = plan(baseTasks(), List.of(baseAvailability().getFirst()));
        assertSessions(result,
                session(UX_REPORT_ID, "05T18:00", "05T20:00"),
                session(JAVA_LAB_ID, "05T20:15", "05T21:15"));
        // Iš 240 min. A pirmą vakarą gavo 60, o B spėjo atlikti visą darbą.
        assertEquals(180, result.unscheduled().getFirst().minutes());
        assertEquals(0, result.unscheduled().get(1).minutes());
    }

    @Test
    void equalPriorityAndDeadlineUseStableLowestId() {
        PlanResult result = plan(List.of(task(9, 60, HIGH, "05T20:15"), task(3, 60, HIGH, "05T20:15")),
                List.of(availability(1, "05T18:00", "05T20:15")));
        assertSessions(result,
                session(3, "05T18:00", "05T19:00"),
                session(9, "05T19:15", "05T20:15"));
    }

    @Test
    void completedTasksAreOmittedAndElapsedDeadlinesRemainUnscheduled() {
        List<Task> tasks = List.of(new Task(1, "Atlikta", octoberTime("05T20:00"), LOW, 0, true),
                new Task(2, "Atlikta su senu likučiu", octoberTime("05T20:00"), HIGH, 120, true),
                task(3, 60, HIGH, "04T20:00"), task(4, 30, MEDIUM, "05T18:00"));
        PlanResult result = plan(tasks, baseAvailability());
        assertSessions(result);
        assertEquals(List.of(new Unscheduled(3, 60, List.of(SchedulingService.ELAPSED_DEADLINE)),
                new Unscheduled(4, 30, List.of(SchedulingService.ELAPSED_DEADLINE))), result.unscheduled());
    }

    @Test
    void recalculationIsDeterministicAndDoesNotConsumeRemainingWork() {
        var tasks = new ArrayList<>(baseTasks());
        var availability = new ArrayList<>(baseAvailability());
        PlanResult first = plan(tasks, availability);
        assertEquals(first, plan(tasks, availability));
        assertEquals(240, tasks.getFirst().remainingMinutes());
        assertFalse(tasks.getFirst().done());
    }

    @Test
    void priorityFirstComparatorChangesOrderWithoutChangingAllocator() {
        List<Task> tasks = List.of(task(1, 60, LOW, "06T21:30"), task(2, 60, HIGH, "07T21:30"));
        List<Availability> availability = List.of(availability(1, "05T18:00", "05T20:15"));
        // Abiem planuokliams duodame tą pačią įvestį. Skiriasi tik užduočių rikiavimo taisyklė.
        PlanResult deadlineFirst = plan(tasks, availability);
        SchedulingService priorityScheduler = new SchedulingService(TaskComparators.priorityFirst());
        PlanResult alternative = priorityScheduler.calculate(tasks, availability, DEMO_START, DEMO_DAYS, settings);

        assertSessions(deadlineFirst,
                session(1, "05T18:00", "05T19:00"),
                session(2, "05T19:15", "05T20:15"));
        assertSessions(alternative,
                session(2, "05T18:00", "05T19:00"),
                session(1, "05T19:15", "05T20:15"));
        assertEquals(List.of(0, 0), alternative.unscheduled().stream().map(Unscheduled::minutes).toList());
    }

    /** Tikriname, kurios laisvo intervalo minutės tinka darbui, kai taikomos pertraukos ir laiko ribos. */
    @Nested
    class TimeWindows {
        @Test
        void overlappingAvailabilityIsMergedWithoutDuplicatedWorkTime() {
            PlanResult result = plan(List.of(task(1, 180, HIGH, "05T21:30")), List.of(
                    availability(1, "05T18:00", "05T19:00"), availability(2, "05T18:30", "05T20:00"),
                    availability(3, "05T19:30", "05T21:30")));
            assertSessions(result,
                    session(1, "05T18:00", "05T20:00"),
                    session(1, "05T20:15", "05T21:15"));
            assertEquals(0, result.unscheduled().getFirst().minutes());
        }

        @Test
        void roundsStartUpAndUsableDurationDown() {
            PlanResult result = scheduler.calculate(List.of(task(1, 120, HIGH, "05T20:00")),
                    List.of(availability(1, "05T17:00", "05T19:07")), octoberTime("05T18:00:01"), 1, settings);
            assertSessions(result, session(1, "05T18:15", "05T19:00"));
            // Pirma tinkama riba yra 18:15, paskutinė 19:00. Telpa 45 iš 120 minučių.
            assertEquals(75, result.unscheduled().getFirst().minutes());
            assertEquals(DEMO_START, TimeWindow.roundUp(DEMO_START));
        }

        @Test
        void subQuarterGapsProduceNoSessionsAndFinishNormally() {
            PlanResult result = plan(List.of(task(1, 15, HIGH, "05T20:00")),
                    List.of(availability(1, "05T18:01", "05T18:29")));
            assertSessions(result);
            assertEquals(15, result.unscheduled().getFirst().minutes());
        }

        @Test
        void midnightSplitsDailyWorkAndPreservesBreak() {
            PlanResult result = scheduler.calculate(List.of(task(1, 120, HIGH, "06T02:00")),
                    List.of(availability(1, "05T23:00", "06T02:00")), octoberTime("05T23:00"), 1,
                    new PlanningSettings(120, 15, 60));
            assertSessions(result,
                    session(1, "05T23:00", "06T00:00"),
                    session(1, "06T00:15", "06T01:15"));
            assertEquals(0, result.unscheduled().getFirst().minutes());
        }

        @Test
        void horizonEndsExactlyAfterLocalCalendarDays() {
            PlanResult result = scheduler.calculate(List.of(task(1, 180, HIGH, "07T20:00")),
                    List.of(availability(1, "06T17:00", "06T21:00")), octoberTime("05T18:00"), 1, settings);
            assertSessions(result, session(1, "06T17:00", "06T18:00"));
            assertEquals(120, result.unscheduled().getFirst().minutes());
            assertTrue(result.unscheduled().getFirst().reasons().contains(SchedulingService.HORIZON_LIMIT));
        }

        @Test
        void freeGapBeforeLaterSessionReservesBreakOnBothSides() {
            // Didesnis dienos limitas leidžia patikrinti abi tarpo ribas iki pat 22:00.
            var calendar = new PlanningCalendar(List.of(window("05T18:00", "05T22:00")),
                    new PlanningSettings(120, 15, 240));
            Session reserved = session(1, "05T19:00", "05T20:00");
            calendar.reserve(reserved);
            Task extra = task(2, 150, LOW, "05T22:00");

            assertEquals(45, calendar.bookNextGap(extra, 150));
            assertEquals(105, calendar.bookNextGap(extra, 105));
            assertEquals(List.of(session(2, "05T18:00", "05T18:45"), reserved,
                    session(2, "05T20:15", "05T22:00")), calendar.sessions());
        }

        @Test
        void shortDeadlineLeavesFirstGapAvailableForNextTask() {
            List<Task> tasks = List.of(task(1, 15, HIGH, "05T18:14"), task(2, 60, LOW, "05T19:00"));

            PlanResult result = plan(tasks, List.of(availability(1, "05T18:00", "05T19:00")));

            assertSessions(result, session(2, "05T18:00", "05T19:00"));
            assertEquals(15, result.unscheduled().getFirst().minutes());
        }

        @Test
        void fullDayReasonUsesOriginalAvailabilityBeforeRounding() {
            // Aukštas prioritetas pirma užpildo dieną. Kitų užduočių terminai yra abipus 18:01 ribos.
            List<Task> tasks = List.of(task(1, 60, HIGH, "05T20:00"),
                    task(2, 15, LOW, "05T18:01"), task(3, 15, LOW, "05T18:02"));
            var priorityScheduler = new SchedulingService(TaskComparators.priorityFirst());

            PlanResult result = priorityScheduler.calculate(tasks, List.of(availability(1, "05T18:01", "05T20:00")),
                    DEMO_START, 1, new PlanningSettings(120, 15, 60));

            assertSessions(result, session(1, "05T18:15", "05T19:15"));
            assertEquals(List.of(SchedulingService.TIME_SHORTAGE), result.unscheduled().get(1).reasons());
            assertEquals(List.of(SchedulingService.TIME_SHORTAGE, SchedulingService.DAILY_LIMIT),
                    result.unscheduled().get(2).reasons());
        }

        @Test
        void naturalGapAlreadyProvidesBreak() {
            PlanResult result = plan(List.of(task(1, 120, HIGH, "05T22:00")),
                    List.of(availability(1, "05T18:00", "05T19:00"), availability(2, "05T19:30", "05T20:30")));
            assertSessions(result,
                    session(1, "05T18:00", "05T19:00"),
                    session(1, "05T19:30", "05T20:30"));
        }

        @Test
        void explicitOffsetsAcrossAutumnClockChangeUseElapsedMinutes() {
            // Rudenį vietinis laikas kartojasi. UTC leidžia patikrinti realiai praėjusias minutes.
            Instant start = Instant.parse("2026-10-25T00:00:00Z");
            Instant end = Instant.parse("2026-10-25T03:00:00Z");
            Task task = new Task(1, "Laikrodžio keitimas", end, HIGH, 120, false);
            PlanResult result = scheduler.calculate(List.of(task), List.of(new Availability(1, start, end)), start, 1, settings);
            assertSessions(result, new Session(1, start, Instant.parse("2026-10-25T02:00:00Z")));
            assertEquals(120, result.sessions().getFirst().minutes());
            assertEquals(0, result.unscheduled().getFirst().minutes());
        }

        @Test
        void crossMidnightBreakIsAppliedBeforeRoundingAtHistoricalClockChange() {
            // 1917 m. sausio 1 d. Vilniaus laikrodis pašoko 11 min. 36 sek. Pertrauka baigiasi 00:26:36.
            Instant start = Instant.parse("1916-12-31T19:36:00Z");
            Instant firstDeadline = Instant.parse("1916-12-31T20:36:00Z");
            Instant end = Instant.parse("1917-01-01T04:00:00Z");
            List<Task> tasks = List.of(new Task(1, "Pirma", firstDeadline, HIGH, 60, false),
                    new Task(2, "Antra", end, HIGH, 60, false));

            PlanResult result = scheduler.calculate(tasks, List.of(new Availability(1, start, end)),
                    start, 1, new PlanningSettings(120, 135, 180));

            // Kitos sesijos pradžia vietos laiku yra 00:30, pirmas ketvirtis po pertraukos.
            assertSessions(result, new Session(1, start, firstDeadline),
                    new Session(2, Instant.parse("1916-12-31T22:54:24Z"), Instant.parse("1916-12-31T23:54:24Z")));
        }
    }

    /** Kiekvienam netinkamam įrašui ar nustatymui planuoklis turi grąžinti validavimo klaidą. */
    @Nested
    class InputValidation {
        @ParameterizedTest
        @ValueSource(ints = {0, -1, 31})
        void rejectsHorizonOutsideOneToThirtyDays(int days) {
            ValidationException error = assertThrows(ValidationException.class,
                    () -> scheduler.calculate(baseTasks(), baseAvailability(), DEMO_START, days, settings));
            assertTrue(error.getMessage().startsWith("Laikotarpis:"));
        }

        @Test
        void rejects1001TasksButAccepts1000() {
            List<Task> tasks = new ArrayList<>();
            for (int id = 1; id <= 1000; id++) {
                tasks.add(task(id, 15, LOW, "05T20:00"));
            }
            // Be laisvo laiko kiekviena priimta užduotis turi likti nesuplanuotų darbų sąraše.
            assertEquals(1000, plan(tasks, List.of()).unscheduled().size());

            tasks.add(task(1001, 15, LOW, "05T20:00"));
            ValidationException error = assertThrows(ValidationException.class, () -> plan(tasks, List.of()));
            assertTrue(error.getMessage().contains("1000"));
        }

        @ParameterizedTest
        @MethodSource("invalidTasks")
        void rejectsMalformedTask(Task invalid) {
            assertThrows(ValidationException.class, () -> plan(List.of(invalid), List.of()));
        }

        private static List<Task> invalidTasks() {
            Instant deadline = octoberTime("05T20:00");
            return List.of(
                    task(0, 15, LOW, "05T20:00"),
                    new Task(1, " ", deadline, LOW, 15, false),
                    new Task(1, "A", null, LOW, 15, false),
                    new Task(1, "A", deadline, null, 15, false));
        }

        @Test
        void rejectsZeroLengthAvailability() {
            Availability emptyWindow = availability(1, "05T20:00", "05T20:00");
            assertThrows(ValidationException.class, () -> plan(List.of(), List.of(emptyWindow)));
        }

        @Test
        void rejectsDuplicateTaskIds() {
            Task repeated = baseTasks().getFirst();
            assertThrows(ValidationException.class, () -> plan(List.of(repeated, repeated), List.of()));
        }

        @ParameterizedTest
        @CsvSource({"0,15,180", "16,15,180", "120,-15,180", "120,1,180", "120,15,0"})
        void rejectsInvalidSettings(int sessionMinutes, int breakMinutes, int dailyMinutes) {
            PlanningSettings invalid = new PlanningSettings(sessionMinutes, breakMinutes, dailyMinutes);
            assertThrows(ValidationException.class,
                    () -> scheduler.calculate(baseTasks(), baseAvailability(), DEMO_START, DEMO_DAYS, invalid));
        }
    }

    private PlanResult plan(List<Task> tasks, List<Availability> availability) {
        return scheduler.calculate(tasks, availability, DEMO_START, DEMO_DAYS, settings);
    }

    private static List<Task> baseTasks() {
        Task javaLab = new Task(JAVA_LAB_ID, "Java laboratorinis", octoberTime("07T21:30"), HIGH, 240, false);
        Task uxReport = new Task(UX_REPORT_ID, "UX ataskaita", octoberTime("06T21:30"), MEDIUM, 120, false);
        return List.of(javaLab, uxReport);
    }

    private static List<Availability> baseAvailability() {
        return List.of(availability(1, "05T18:00", "05T21:30"), availability(2, "06T18:00", "06T21:30"));
    }

    private static Task task(long id, int minutes, Priority priority, String deadline) {
        return new Task(id, "Užduotis " + id, octoberTime(deadline), priority, minutes, false);
    }

    private static Availability availability(long id, String start, String end) {
        return new Availability(id, octoberTime(start), octoberTime(end));
    }

    private static TimeWindow window(String start, String end) {
        return new TimeWindow(octoberTime(start), octoberTime(end));
    }

    private static Session session(long id, String start, String end) {
        return new Session(id, octoberTime(start), octoberTime(end));
    }

    // „05T18:00“ reiškia spalio 5 d. 18 val. Vilniuje. Skaičiavimui perduodamas tikslus laiko momentas.
    private static Instant octoberTime(String dayAndTime) {
        return LocalDateTime.parse("2026-10-" + dayAndTime).atZone(PlanningSettings.ZONE).toInstant();
    }

    // List.of išlaiko eilę, todėl patikra aptinka ir sukeistas, ir papildomas sesijas.
    private static void assertSessions(PlanResult result, Session... expected) {
        assertEquals(List.of(expected), result.sessions());
    }

    private static int scheduledMinutesFor(PlanResult result, long taskId) {
        return result.sessions().stream()
                .filter(session -> session.taskId() == taskId)
                .mapToInt(Session::minutes)
                .sum();
    }
}
