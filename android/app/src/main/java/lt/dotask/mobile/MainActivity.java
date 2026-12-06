package lt.dotask.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import retrofit2.Call;

import static lt.dotask.mobile.DoTaskApi.*;
import static lt.dotask.mobile.ServerConnection.read;

public class MainActivity extends Activity {
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private DoTaskApi api;
    private PlanningView planning;
    private EntryForms forms;
    private String token;
    private int generation;
    private boolean busy;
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
        api = ServerConnection.api(null, null);
        click(R.id.login, this::login);
        click(R.id.register, () -> {
            var call = api.register(new Credentials(text(R.id.username), text(R.id.password)));
            execute(() -> ServerConnection.readEmpty(call), ignored -> {
                field(R.id.password).setText("");
                status("Paskyra sukurta. Prisijunkite savo vardu.");
            });
        });
        click(R.id.tab_tasks, () -> showPage(true));
        click(R.id.tab_agenda, () -> showPage(false));
        showPage(true);
        click(R.id.logout, this::logout);
        click(R.id.workspaces, this::chooseSpace);
        click(R.id.personal_space, this::personalSpace);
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
        var connection = ServerConnection.api(null, null);
        execute(() -> read(connection.login(input)), session -> {
            SessionReminder.cancel(this);
            token = session.token();
            api = ServerConnection.api(token, null);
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
            clearWorkspace();
            if (spaces.isEmpty()) {
                ((Button) findViewById(R.id.workspaces)).setText("Atnaujinti erdves");
                ((TextView) findViewById(R.id.no_spaces)).setText("Sukurkite savo erdvę ir pradėkite planuoti. Jei savininkas jus pridėjo prie bendros erdvės, spauskite „Atnaujinti erdves“.");
                visible(R.id.no_spaces, true);
                visible(R.id.personal_space, true);
                status("");
                return;
            }
            String[] names = spaces.stream().map(Space::name).toArray(String[]::new);
            status("Pasirinkite darbo erdvę.");
            new AlertDialog.Builder(this).setTitle("Darbo erdvė")
                    .setItems(names, (dialog, index) -> openSpace(spaces.get(index)))
                    .setNeutralButton("Mano asmeninė erdvė", (dialog, which) -> personalSpace()).show();
        });
    }

    private void personalSpace() {
        var call = api.personalSpace();
        execute(() -> read(call), this::openSpace);
    }

    private void openSpace(Space space) {
        clearWorkspace();
        api = ServerConnection.api(token, space.key());
        ((Button) findViewById(R.id.workspaces)).setText(space.name() + " · keisti erdvę");
        refresh(null, "");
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

    private record Snapshot(List<Task> tasks, List<Interval> intervals, Schedule schedule) {}

    private void refresh(Call<?> change, String message) {
        var connection = api;
        execute(() -> {
            if (change != null) ServerConnection.readEmpty(change);
            return new Snapshot(read(connection.tasks()), read(connection.availability()), read(connection.schedule()));
        }, data -> {
            planning.tasks(data.tasks(), this::editTask);
            planning.intervals(data.intervals(), this::editInterval);
            visible(R.id.planning_panel, true);
            visible(R.id.navigation, true);
            display(data.schedule());
            status(message);
        });
    }

    private void plan() {
        int days;
        try { days = Integer.parseInt(text(R.id.days)); }
        catch (NumberFormatException ex) { field(R.id.days).setError("Įrašykite dienų skaičių."); return; }
        var call = api.plan(new Plan(text(R.id.start), days));
        execute(() -> read(call), plan -> {
            display(plan);
            status("Grafikas perskaičiuotas.");
        });
    }

    private void display(Schedule plan) {
        planning.schedule(plan);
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
            if (rejected.status == 403) clearWorkspace();
            status(rejected.getMessage());
        } else {
            status("Nepavyko susisiekti su serveriu. Patikrinkite ryšį ir pakartokite veiksmą.");
        }
        nextSession = null;
        SessionReminder.cancel(this);
        planning.clearSchedule("Grafikas neatnaujintas.");
    }

    private void clearWorkspace() {
        nextSession = null;
        SessionReminder.cancel(this);
        planning.clear();
        visible(R.id.no_spaces, false);
        visible(R.id.personal_space, false);
        visible(R.id.planning_panel, false);
        visible(R.id.navigation, false);
        showPage(true);
        ((Button) findViewById(R.id.workspaces)).setText("Pasirinkti erdvę");
        field(R.id.start).setText("2026-10-05T18:00");
        field(R.id.days).setText("3");
    }

    private void logout() {
        generation++;
        busy = false;
        token = null;
        api = ServerConnection.api(null, null);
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
