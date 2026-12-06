package lt.dotask.domain;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlannerMeasurement {
    private static final LocalDate FIRST = LocalDate.of(2026, 10, 5);
    private static final Instant START = at(0, 18, 0);
    private static final Path OUTPUT = Path.of("target", "measurements");

    private static Instant at(int day, int hour, int minute) {
        return FIRST.plusDays(day).atTime(hour, minute).atZone(PlanningSettings.ZONE).toInstant();
    }

    private static List<Task> tasks(int count) {
        var random = new Random(42);
        var tasks = new ArrayList<Task>();
        for (int id = 1; id <= count; id++) {
            int minutes = 15 * (1 + random.nextInt(16));
            Priority priority = Priority.values()[random.nextInt(3)];
            Instant deadline = at(random.nextInt(30), 22, 30);
            tasks.add(new Task(id, "Darbas " + id, deadline, priority, minutes, false));
        }
        return tasks;
    }

    private static List<Availability> intervals() {
        var windows = new ArrayList<Availability>();
        for (int day = 0; day < 30; day++) windows.add(new Availability(day + 1, at(day, 18, 0), at(day, 22, 30)));
        return windows;
    }

    @Test
    void measureFullCalculation() throws Exception {
        Files.createDirectories(OUTPUT);
        var scheduler = new SchedulingService();
        var windows = intervals();
        var settings = PlanningSettings.defaults();
        try (var csv = Files.newBufferedWriter(OUTPUT.resolve("module.csv"))) {
            csv.write("tasks,iteration,elapsed_ns,success\n");
            for (int size : List.of(100, 500, 1000)) {
                var tasks = tasks(size);
                for (int i = 0; i < 20; i++) scheduler.calculate(tasks, windows, START, 30, settings);
                for (int i = 1; i <= 100; i++) {
                    // Laikmatį paleidžiame po duomenų paruošimo ir apšilimo, prieš visą calculate kvietimą.
                    long start = System.nanoTime();
                    boolean ok = false;
                    long elapsed;
                    try {
                        var result = scheduler.calculate(tasks, windows, START, 30, settings);
                        elapsed = System.nanoTime() - start;
                        assertEquals(size, result.unscheduled().size());
                        ok = true;
                    } finally {
                        if (!ok) csv.write(size + "," + i + "," + (System.nanoTime() - start) + ",false\n");
                    }
                    csv.write(size + "," + i + "," + elapsed + ",true\n");
                }
            }
        }
        writeHttpFixture(scheduler, windows, settings);
    }

    private void writeHttpFixture(SchedulingService scheduler, List<Availability> windows, PlanningSettings settings) throws Exception {
        var tasks = tasks(500);
        var rows = new ArrayList<String>();
        for (var task : tasks) rows.add(task.id() + "," + task.deadline() + "," + task.priority() + "," + task.remainingMinutes());
        Files.write(OUTPUT.resolve("tasks.csv"), rows);
        rows.clear();
        for (var w : windows) rows.add(w.id() + "," + w.start() + "," + w.end());
        Files.write(OUTPUT.resolve("availability.csv"), rows);
        var expected = scheduler.calculate(tasks, windows, START, 30, settings);
        var signature = new StringBuilder();
        for (var s : expected.sessions()) signature.append(s.taskId()).append(',').append(s.start()).append(',').append(s.end()).append('\n');
        for (var u : expected.unscheduled()) signature.append(u.taskId()).append(',').append(u.minutes()).append('\n');
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(signature.toString().getBytes(StandardCharsets.UTF_8));
        Files.writeString(OUTPUT.resolve("expected.sha256"), HexFormat.of().formatHex(digest));
    }
}
