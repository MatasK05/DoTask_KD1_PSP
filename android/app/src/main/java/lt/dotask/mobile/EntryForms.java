package lt.dotask.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.view.View;
import android.widget.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static lt.dotask.mobile.DoTaskApi.*;

final class EntryForms {
    private final Activity screen;
    private static final String[] PRIORITIES = {"LOW", "MEDIUM", "HIGH"};
    EntryForms(Activity screen) { this.screen = screen; }

    void workspace(Consumer<NewSpace> save) {
        nameForm("Nauja erdvė", "Erdvės pavadinimas", "Sukurti erdvę", 100, value -> save.accept(new NewSpace(value)));
    }

    void memberName(Consumer<String> save) {
        nameForm("Pridėti narį", "Registruotas vardas", "Pridėti", 60, save);
    }

    private void nameForm(String title, String label, String action, int maxLength, Consumer<String> save) {
        View form = screen.getLayoutInflater().inflate(R.layout.edit_name, null);
        ((TextView) form.findViewById(R.id.name_label)).setText(label);
        EditText name = form.findViewById(R.id.entry_name);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        var dialog = new AlertDialog.Builder(screen).setTitle(title).setView(scroll(form))
                .setNegativeButton("Atšaukti", null).setPositiveButton(action, null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) {
                name.setError("Užpildykite šį lauką.");
                return;
            }
            save.accept(value);
            dialog.dismiss();
        });
    }

    void members(List<Member> members, PlanContext context, BiConsumer<Member,Boolean> change, Runnable invite) {
        boolean owner = context.role().equals("OWNER");
        boolean shared = context.sharedPlan() || context.canSwitchPlan();
        var list = new LinearLayout(screen);
        list.setOrientation(LinearLayout.VERTICAL);
        var builder = new AlertDialog.Builder(screen).setTitle("Erdvės nariai").setView(scroll(list)).setNegativeButton("Uždaryti", null);
        if (owner) builder.setPositiveButton("Pridėti narį", (dialog, which) -> invite.run());
        var dialog = builder.create();
        for (Member member : members) {
            View row = screen.getLayoutInflater().inflate(R.layout.workspace_member, list, false);
            ((TextView) row.findViewById(R.id.member_username)).setText(member.username());
            boolean invited = member.role().equals("MEMBER");
            String role = invited ? "Narys" : "Savininkas";
            if (shared && invited && !owner) role += member.canEditPlan() ? " · Gali redaguoti" : " · Tik peržiūra";
            ((TextView) row.findViewById(R.id.member_role)).setText(role);
            if (shared && invited && owner) {
                CheckBox edit = row.findViewById(R.id.member_edit);
                edit.setVisibility(View.VISIBLE);
                edit.setContentDescription(member.username() + " – gali redaguoti erdvės planą");
                edit.setChecked(member.canEditPlan());
                edit.setOnCheckedChangeListener((button, checked) -> { dialog.dismiss(); change.accept(member, checked); });
            }
            list.addView(row);
        }
        dialog.show();
    }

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
        var builder = new AlertDialog.Builder(screen).setTitle(title).setView(scroll(form))
                .setNegativeButton("Atšaukti", null).setPositiveButton("Išsaugoti", null);
        if (delete != null) builder.setNeutralButton("Pašalinti", (dialog, which) ->
                new AlertDialog.Builder(screen).setMessage("Pašalinti šį įrašą?")
                        .setNegativeButton("Atšaukti", null)
                        .setPositiveButton("Pašalinti", (confirm, action) -> delete.run()).show());
        return builder.show();
    }

    private ScrollView scroll(View content) {
        var scroll = new ScrollView(screen);
        scroll.addView(content);
        return scroll;
    }
}
