package lt.dotask.domain;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static lt.dotask.domain.PlanningSettings.STEP_MINUTES;
import static lt.dotask.domain.PlanningSettings.ZONE;

/** Pusiau atviras intervalas [start, end). Sesija gali baigtis tiksliai ties jo pabaiga. */
record TimeWindow(Instant start, Instant end) {
    static List<TimeWindow> dailyWindows(List<Availability> availability, TimeWindow horizon) {
        List<TimeWindow> clipped = availability.stream()
                .map(interval -> new TimeWindow(later(interval.start(), horizon.start), earlier(interval.end(), horizon.end)))
                .filter(window -> window.start.isBefore(window.end))
                .sorted(Comparator.comparing(TimeWindow::start))
                .toList();

        List<TimeWindow> days = new ArrayList<>();
        for (TimeWindow window : mergeTouching(clipped)) {
            window.splitAtMidnight(days);
        }
        return days;
    }

    private static List<TimeWindow> mergeTouching(List<TimeWindow> sorted) {
        List<TimeWindow> merged = new ArrayList<>();
        for (TimeWindow window : sorted) {
            if (merged.isEmpty() || merged.getLast().end.isBefore(window.start)) {
                merged.add(window);
                continue;
            }
            TimeWindow previous = merged.removeLast();
            merged.add(new TimeWindow(previous.start, later(previous.end, window.end)));
        }
        return merged;
    }

    private void splitAtMidnight(List<TimeWindow> days) {
        Instant cursor = start;
        while (cursor.isBefore(end)) {
            // Vietinė diena keičiant laikrodį gali trukti 23 arba 25 valandas.
            Instant nextMidnight = cursor.atZone(ZONE).toLocalDate().plusDays(1).atStartOfDay(ZONE).toInstant();
            Instant dayEnd = earlier(end, nextMidnight);
            days.add(new TimeWindow(cursor, dayEnd));
            cursor = dayEnd;
        }
    }

    boolean contains(Session session) {
        return !session.start().isBefore(start) && !session.end().isAfter(end);
    }

    static Instant roundUp(Instant time) {
        ZonedDateTime local = time.atZone(ZONE);
        ZonedDateTime floor = local.withMinute(local.getMinute() / STEP_MINUTES * STEP_MINUTES)
                .withSecond(0).withNano(0);
        return floor.toInstant().equals(time) ? time : floor.plusMinutes(STEP_MINUTES).toInstant();
    }

    static Instant earlier(Instant left, Instant right) {
        return left.isBefore(right) ? left : right;
    }

    private static Instant later(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }
}
