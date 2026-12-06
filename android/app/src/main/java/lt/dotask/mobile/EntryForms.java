package lt.dotask.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.*;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static lt.dotask.mobile.DoTaskApi.*;

final class EntryForms {
    private final Activity screen;
    private static final String[] PRIORITIES = {"LOW", "MEDIUM", "HIGH"};
    EntryForms(Activity screen) { this.screen = screen; }

    void task(Task value, Consumer<EditTask> save, Runnable delete) {
        View form = screen.getLayoutInflater().inflate(R.layout.edit_task, null);
        EditText title = form.findViewById(R.id.title), deadline = form.findViewById(R.id.deadline);
        EditText minutes = form.findViewById(R.id.minutes);
        CheckBox done = form.findViewById(R.id.done);
        Spinner priority = form.findViewById(R.id.priority);
        priority.setAdapter(new ArrayAdapter<>(screen, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Žemas", "Vidutinis", "Aukštas"}));
        priority.setSelection(value == null ? 1 : java.util.Arrays.asList(PRIORITIES).indexOf(value.priority()));
        minutes.setText(value == null ? "60" : Integer.toString(value.remainingMinutes()));
        if (value != null) {
            title.setText(value.title());
            deadline.setText(PlanningView.localInput(value.deadline()));
            done.setChecked(value.done());
        }
        var dialog = dialog(value == null ? "Nauja užduotis" : "Keisti užduotį", form, delete);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int remaining;
            try { remaining = Integer.parseInt(minutes.getText().toString()); }
            catch (NumberFormatException ex) { minutes.setError("Įrašykite minutes."); return; }
            save.accept(new EditTask(title.getText().toString(), deadline.getText().toString(),
                    PRIORITIES[priority.getSelectedItemPosition()], remaining, done.isChecked()));
            dialog.dismiss();
        });
    }

    void interval(Interval value, Consumer<Map<String,String>> save, Runnable delete) {
        View form = screen.getLayoutInflater().inflate(R.layout.edit_interval, null);
        EditText start = form.findViewById(R.id.from), end = form.findViewById(R.id.until);
        if (value != null) {
            start.setText(PlanningView.localInput(value.start()));
            end.setText(PlanningView.localInput(value.end()));
        }
        var dialog = dialog(value == null ? "Naujas laisvas laikas" : "Keisti laiką", form, delete);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Map<String,String> input = new HashMap<>();
            input.put("start", start.getText().toString());
            input.put("end", end.getText().toString());
            save.accept(input);
            dialog.dismiss();
        });
    }

    private AlertDialog dialog(String title, View form, Runnable delete) {
        var builder = new AlertDialog.Builder(screen).setTitle(title).setView(form)
                .setNegativeButton("Atšaukti", null).setPositiveButton("Išsaugoti", null);
        if (delete != null) builder.setNeutralButton("Pašalinti", (dialog, which) ->
                new AlertDialog.Builder(screen).setMessage("Pašalinti šį įrašą?")
                        .setNegativeButton("Atšaukti", null)
                        .setPositiveButton("Pašalinti", (confirm, action) -> delete.run()).show());
        return builder.show();
    }
}
