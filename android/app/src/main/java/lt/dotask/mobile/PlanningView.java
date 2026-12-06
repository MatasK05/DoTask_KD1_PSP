package lt.dotask.mobile;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static lt.dotask.mobile.DoTaskApi.*;

final class PlanningView {
    private static final ZoneId VILNIUS = ZoneId.of("Europe/Vilnius");
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(VILNIUS);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy 'm.' MMMM d 'd.'", Locale.forLanguageTag("lt-LT"));
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm").withZone(VILNIUS);
    private final Activity screen;
    private final Map<Long,String> titles = new HashMap<>();

    PlanningView(Activity screen) { this.screen = screen; }

    static String localInput(String utc) {
        return Instant.parse(utc).atZone(VILNIUS).toOffsetDateTime().toString();
    }

    void tasks(List<Task> tasks, Consumer<Task> edit) {
        LinearLayout list = screen.findViewById(R.id.task_list);
        list.removeAllViews();
        titles.clear();
        for (Task task : tasks) {
            titles.put(task.id(), task.title());
            View card = card(list, task.title(), "Terminas " + DISPLAY.format(Instant.parse(task.deadline())),
                    task.done() ? "Atlikta" : task.remainingMinutes() + " min.");
            if (edit != null) {
                card.setFocusable(true);
                card.setOnClickListener(v -> edit.accept(task));
            }
        }
    }

    void intervals(List<Interval> intervals, Consumer<Interval> edit) {
        LinearLayout list = screen.findViewById(R.id.interval_list);
        list.removeAllViews();
        for (Interval interval : intervals) {
            var start = Instant.parse(interval.start());
            var end = Instant.parse(interval.end());
            View card = card(list, timeRange(start, end), DAY.format(start.atZone(VILNIUS)), minutes(start, end));
            if (edit != null) {
                card.setFocusable(true);
                card.setOnClickListener(v -> edit.accept(interval));
            }
        }
    }

    private View card(LinearLayout list, String title, String detail, String value) {
        View row = screen.getLayoutInflater().inflate(R.layout.agenda_card, list, false);
        ((TextView) row.findViewById(R.id.card_title)).setText(title);
        ((TextView) row.findViewById(R.id.card_detail)).setText(detail);
        ((TextView) row.findViewById(R.id.card_value)).setText(value);
        list.addView(row);
        return row;
    }

    void schedule(Schedule plan, boolean writable) {
        String notice = "";
        if (plan.planningStart() == null) notice = writable ? "Grafiko dar nėra. Įveskite pradžią ir spauskite „Perskaičiuoti“." : "Erdvės grafikas dar nesudarytas.";
        else if (plan.stale()) notice = "Įvestis pakeista. Rodomas ankstesnis grafikas.";
        else if (plan.sessions().isEmpty()) notice = "Šiuo laikotarpiu darbo sesijų nesuplanuota.";
        clearSchedule(notice);
        LinearLayout sessions = screen.findViewById(R.id.sessions);
        LocalDate previous = null;
        for (Slot slot : plan.sessions()) {
            var start = Instant.parse(slot.start());
            var end = Instant.parse(slot.end());
            LocalDate day = start.atZone(VILNIUS).toLocalDate();
            if (!day.equals(previous)) {
                var heading = new TextView(screen);
                heading.setText(DAY.format(day));
                heading.setTextColor(0xFFF3D690);
                heading.setTextSize(15);
                heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                heading.setPadding(0, Math.round(14 * screen.getResources().getDisplayMetrics().density), 0, 0);
                sessions.addView(heading);
                previous = day;
            }
            card(sessions, title(slot.taskId()), timeRange(start, end), minutes(start, end));
        }
        LinearLayout balances = screen.findViewById(R.id.balances);
        screen.findViewById(R.id.balance_heading).setVisibility(plan.unscheduled().isEmpty() ? View.GONE : View.VISIBLE);
        for (Balance balance : plan.unscheduled()) {
            String reason = balance.minutes() == 0 ? "Visas darbas suplanuotas" : String.join(" ", balance.reasons());
            View row = card(balances, title(balance.taskId()), reason, balance.minutes() + " min.");
            row.setBackgroundResource(R.drawable.paper);
            ((TextView) row.findViewById(R.id.card_title)).setTextColor(0xFFF8F4F4);
            ((TextView) row.findViewById(R.id.card_detail)).setTextColor(0xFFCCC1B4);
        }
    }

    private static String timeRange(Instant start, Instant end) {
        boolean sameDay = start.atZone(VILNIUS).toLocalDate().equals(end.atZone(VILNIUS).toLocalDate());
        return CLOCK.format(start) + " – " + (sameDay ? CLOCK : DISPLAY).format(end);
    }

    private static String minutes(Instant start, Instant end) {
        return Duration.between(start, end).toMinutes() + " min.";
    }

    void clearSchedule(String message) {
        ((LinearLayout) screen.findViewById(R.id.sessions)).removeAllViews();
        ((LinearLayout) screen.findViewById(R.id.balances)).removeAllViews();
        screen.findViewById(R.id.balance_heading).setVisibility(View.GONE);
        TextView notice = screen.findViewById(R.id.schedule);
        notice.setText(message);
        notice.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    String title(long id) { return titles.getOrDefault(id, "Užduotis " + id); }
    void clear() {
        titles.clear();
        ((LinearLayout) screen.findViewById(R.id.task_list)).removeAllViews();
        ((LinearLayout) screen.findViewById(R.id.interval_list)).removeAllViews();
        clearSchedule("");
    }
}
