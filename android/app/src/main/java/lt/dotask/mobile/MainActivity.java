package lt.dotask.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.time.Instant;
import java.util.List;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import retrofit2.Call;

import static lt.dotask.mobile.DoTaskApi.*;
import static lt.dotask.mobile.ServerConnection.read;

public class MainActivity extends Activity {
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable sync = new Runnable() {
        @Override public void run() {
            checkForChanges();
            timer.postDelayed(this, 3000);
        }
    };
    private DoTaskApi api;
    private PlanningView planning;
    private EntryForms forms;
    private String token;
    private Space currentSpace;
    private PlanContext planContext;
    private int generation;
    private boolean busy;
    private boolean checkingVersion;
    private String displayedStart, displayedDays;
    private boolean askedForNotifications;
    private Slot nextSession;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        View root = findViewById(R.id.root);
        int side = root.getPaddingLeft(), vertical = root.getPaddingTop();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(side + insets.getSystemWindowInsetLeft(), vertical + insets.getSystemWindowInsetTop(),
                    side + insets.getSystemWindowInsetRight(), vertical + insets.getSystemWindowInsetBottom());
            return insets;
        });
        forms = new EntryForms(this);
        planning = new PlanningView(this);
        api = ServerConnection.api(null, null, false);
        click(R.id.login, this::login);
        click(R.id.register, () -> {
            var call = api.register(new Credentials(text(R.id.username), text(R.id.password)));
            execute(() -> ServerConnection.readEmpty(call), ignored -> {
                field(R.id.password).setText("");
                status("Paskyra sukurta. Prisijunkite savo vardu.");
            });
        });
        click(R.id.tab_tasks, () -> { showPage(true); refresh(null, ""); });
        click(R.id.tab_agenda, () -> { showPage(false); refresh(null, ""); });
        showPage(true);
        click(R.id.logout, this::logout);
        click(R.id.workspaces, this::chooseSpace);
        click(R.id.plan_view, this::choosePlan);
        click(R.id.members, this::showMembers);
        click(R.id.personal_space, this::personalSpace);
        click(R.id.new_space, this::createSpace);
        click(R.id.new_task, () -> editTask(null));
        click(R.id.new_interval, () -> editInterval(null));
        click(R.id.plan, this::plan);
    }

    private void click(int id, Runnable action) {
        findViewById(id).setOnClickListener(v -> { if (!busy || id == R.id.logout) action.run(); });
    }

    private void showPage(boolean tasks) {
        visible(R.id.tasks_page, tasks);
        visible(R.id.agenda_page, !tasks);
        findViewById(R.id.tab_tasks).setSelected(tasks);
        findViewById(R.id.tab_agenda).setSelected(!tasks);
        findViewById(R.id.scroll).scrollTo(0, 0);
    }

    private void login() {
        var input = new Credentials(text(R.id.username), text(R.id.password));
        var connection = ServerConnection.api(null, null, false);
        execute(() -> read(connection.login(input)), session -> {
            SessionReminder.cancel(this);
            token = session.token();
            api = ServerConnection.api(token, null, false);
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field(R.id.password).getWindowToken(), 0);
            field(R.id.password).setText("");
            visible(R.id.login_panel, false);
            visible(R.id.account_panel, true);
            visible(R.id.logout, true);
            chooseSpace();
        });
    }

    private void chooseSpace() {
        var connection = api;
        execute(() -> read(connection.spaces()), spaces -> {
            if (currentSpace != null && !spaces.contains(currentSpace)) clearWorkspace();
            if (spaces.isEmpty()) {
                ((Button) findViewById(R.id.workspaces)).setText("Atnaujinti erdves");
                ((TextView) findViewById(R.id.no_spaces)).setText("Sukurkite savo erdvę ir pradėkite planuoti. Jei savininkas jus pridėjo prie bendros erdvės, spauskite „Atnaujinti erdves“.");
                visible(R.id.no_spaces, true);
                visible(R.id.personal_space, true);
                visible(R.id.new_space, true);
                status("");
                return;
            }
            String[] names = spaces.stream().map(Space::name).toArray(String[]::new);
            status(currentSpace == null ? "Pasirinkite darbo erdvę." : "");
            new AlertDialog.Builder(this).setTitle("Darbo erdvė")
                    .setItems(names, (dialog, index) -> openSpace(spaces.get(index)))
                    .setPositiveButton("Nauja erdvė", (dialog, which) -> createSpace())
                    .setNeutralButton("Mano asmeninė erdvė", (dialog, which) -> personalSpace()).show();
        });
    }

    private void personalSpace() {
        var call = api.personalSpace();
        execute(() -> read(call), this::openSpace);
    }

    private void createSpace() {
        forms.workspace(input -> {
            var call = api.createSpace(input);
            execute(() -> read(call), this::openSpace);
        });
    }

    private void openSpace(Space space) {
        openSpace(space, false, "");
    }

    private void openSpace(Space space, boolean personal, String message) {
        clearWorkspace();
        currentSpace = space;
        api = ServerConnection.api(token, space.key(), personal);
        ((Button) findViewById(R.id.workspaces)).setText(space.name() + " · keisti erdvę");
        refresh(null, message);
    }

    private void choosePlan() {
        new AlertDialog.Builder(this).setTitle("Rodomas planas")
                .setSingleChoiceItems(new String[]{"Erdvės planas", "Mano asmeninis planas"}, planContext.sharedPlan() ? 0 : 1,
                        (dialog, index) -> { dialog.dismiss(); openSpace(currentSpace, index == 1, ""); }).show();
    }

    private void showMembers() {
        var call = api.members();
        execute(() -> read(call), members -> {
            status("");
            forms.members(members, planContext, this::setPermission, this::invite);
        });
    }

    private void setPermission(Member member, boolean allowed) {
        var call = api.permission(member.userId(), new EditPermission(allowed));
        execute(() -> ServerConnection.readEmpty(call), ignored -> showMembers());
    }

    private void invite() {
        forms.memberName(name -> {
            var call = api.addMember(Collections.singletonMap("username", name));
            execute(() -> ServerConnection.readEmpty(call), ignored -> showMembers());
        });
    }

    private void editTask(Task task) {
        if (busy) return;
        forms.task(task, input -> refresh(task == null ? api.create(input) : api.update(task.id(), input),
                "Užduotis išsaugota. Perskaičiuokite grafiką."),
                task == null ? null : () -> refresh(api.deleteTask(task.id()), "Užduotis pašalinta. Perskaičiuokite grafiką."));
    }

    private void editInterval(Interval interval) {
        if (busy) return;
        forms.interval(interval, input -> refresh(interval == null ? api.createInterval(input) : api.updateInterval(interval.id(), input),
                "Prieinamumas išsaugotas. Perskaičiuokite grafiką."),
                interval == null ? null : () -> refresh(api.deleteInterval(interval.id()), "Intervalas pašalintas. Perskaičiuokite grafiką."));
    }

    private record Snapshot(PlanContext context, List<Task> tasks, List<Interval> intervals, Schedule schedule) {}

    private void refresh(Call<?> change, String message) {
        var connection = api;
        execute(() -> {
            if (change != null) ServerConnection.readEmpty(change);
            return new Snapshot(read(connection.context()), read(connection.tasks()), read(connection.availability()), read(connection.schedule()));
        }, data -> {
            planContext = data.context();
            boolean writable = planContext.canEditPlan();
            String view = planContext.sharedPlan() ? "Erdvės planas" : "Mano asmeninis planas";
            ((Button) findViewById(R.id.plan_view)).setText(view);
            ((TextView) findViewById(R.id.task_heading)).setText(planContext.sharedPlan() ? "Erdvės užduotys" : "Mano užduotys");
            visible(R.id.plan_view, planContext.canSwitchPlan());
            visible(R.id.read_only, !writable);
            visible(R.id.members, true);
            visible(R.id.new_task, writable);
            visible(R.id.new_interval, writable);
            visible(R.id.plan_form, writable);
            planning.tasks(data.tasks(), writable ? this::editTask : null);
            planning.intervals(data.intervals(), writable ? this::editInterval : null);
            visible(R.id.planning_panel, true);
            visible(R.id.navigation, true);
            display(data.schedule(), false);
            status(message);
        });
    }

    private void plan() {
        int days;
        try { days = Integer.parseInt(text(R.id.days)); }
        catch (NumberFormatException ex) { field(R.id.days).setError("Įrašykite dienų skaičių."); return; }
        var call = api.plan(new Plan(text(R.id.start), days));
        execute(() -> read(call), plan -> {
            display(plan, true);
            status("Grafikas perskaičiuotas.");
        });
    }

    @Override protected void onResume() {
        super.onResume();
        timer.post(sync);
    }

    @Override protected void onPause() {
        timer.removeCallbacks(sync);
        super.onPause();
    }

    private void checkForChanges() {
        if (planContext == null || busy || checkingVersion || !hasWindowFocus()) return;
        var previous = planContext;
        var call = api.version();
        checkingVersion = true;
        network.submit(() -> {
            try {
                var version = read(call);
                runOnUiThread(() -> {
                    checkingVersion = false;
                    if (isDestroyed() || busy || !hasWindowFocus() || planContext != previous) return;
                    if (!version.equals(previous.version())) refresh(null, "");
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    checkingVersion = false;
                    if (!isDestroyed() && !busy && planContext == previous && ex instanceof ServerConnection.Rejected) failed(ex);
                });
            }
        });
    }

    private void display(Schedule plan, boolean justSaved) {
        boolean unchanged = text(R.id.start).equals(displayedStart) && text(R.id.days).equals(displayedDays);
        if (plan.planningStart() != null && (justSaved || unchanged)) {
            setPeriod(PlanningView.localInput(plan.planningStart()), String.valueOf(plan.horizonDays()));
        }
        planning.schedule(plan, planContext.canEditPlan());
        SessionReminder.cancel(this);
        nextSession = plan.stale() ? null : plan.sessions().stream()
                .filter(slot -> Instant.parse(slot.start()).isAfter(Instant.now())).findFirst().orElse(null);
        if (nextSession == null) return;
        if (SessionReminder.allowed(this)) setReminder();
        else if (Build.VERSION.SDK_INT >= 33 && !askedForNotifications) {
            askedForNotifications = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    private void setReminder() {
        if (nextSession != null) SessionReminder.schedule(this, Instant.parse(nextSession.start()), planning.title(nextSession.taskId()));
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 1 && SessionReminder.allowed(this)) setReminder();
    }

    private <T> void execute(Callable<T> work, Consumer<T> success) {
        if (busy) return;
        busy = true;
        int request = generation;
        status("Jungiamasi prie serverio…");
        network.submit(() -> {
            try {
                T result = work.call();
                runOnUiThread(() -> {
                    if (generation != request || isDestroyed()) return;
                    busy = false;
                    success.accept(result);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (generation != request || isDestroyed()) return;
                    busy = false;
                    failed(ex);
                });
            }
        });
    }

    private void failed(Exception ex) {
        if (ex instanceof ServerConnection.Rejected rejected) {
            if (rejected.status == 401) logout();
            if (rejected.status == 403 && currentSpace != null) {
                var previous = currentSpace;
                var call = api.spaces();
                clearWorkspace();
                execute(() -> read(call), spaces -> {
                    if (spaces.contains(previous)) openSpace(previous, false, rejected.getMessage());
                    else status(rejected.getMessage());
                });
                return;
            }
            status(rejected.getMessage());
        } else {
            status("Nepavyko susisiekti su serveriu. Patikrinkite ryšį ir pakartokite veiksmą.");
        }
        nextSession = null;
        SessionReminder.cancel(this);
        planning.clearSchedule("Grafikas neatnaujintas.");
    }

    private void clearWorkspace() {
        currentSpace = null;
        planContext = null;
        nextSession = null;
        SessionReminder.cancel(this);
        planning.clear();
        visible(R.id.no_spaces, false);
        visible(R.id.personal_space, false);
        visible(R.id.new_space, false);
        visible(R.id.members, false);
        visible(R.id.plan_view, false);
        visible(R.id.read_only, false);
        visible(R.id.planning_panel, false);
        visible(R.id.navigation, false);
        showPage(true);
        ((Button) findViewById(R.id.workspaces)).setText("Pasirinkti erdvę");
        setPeriod("2026-10-05T18:00", "3");
    }

    private void setPeriod(String start, String days) {
        displayedStart = start;
        displayedDays = days;
        field(R.id.start).setText(start);
        field(R.id.days).setText(days);
    }

    private void logout() {
        generation++;
        busy = false;
        token = null;
        api = ServerConnection.api(null, null, false);
        clearWorkspace();
        visible(R.id.account_panel, false);
        visible(R.id.logout, false);
        visible(R.id.login_panel, true);
        field(R.id.username).setText("");
        field(R.id.password).setText("");
        status("Atsijungėte.");
    }

    private EditText field(int id) { return findViewById(id); }
    private String text(int id) { return field(id).getText().toString(); }
    private void visible(int id, boolean show) { findViewById(id).setVisibility(show ? View.VISIBLE : View.GONE); }
    private void status(String message) {
        ((TextView) findViewById(R.id.status)).setText(message);
        visible(R.id.status, !message.isEmpty());
    }
    @Override protected void onDestroy() { network.shutdownNow(); super.onDestroy(); }
}
