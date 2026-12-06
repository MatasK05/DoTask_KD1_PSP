package lt.dotask.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lt.dotask.application.*;
import lt.dotask.domain.*;
import lt.dotask.persistence.WorkspaceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** Priima HTTP įvestį, patikrina erdvės narystę ir perduoda darbą taikomajai paslaugai. */
@RestController
@RequestMapping(value = "/api", produces = MediaType.APPLICATION_JSON_VALUE + ";charset=UTF-8")
public class PlanningController {
    private final PlanningApplicationService service;
    private final WorkspaceAccess contexts;

    private final WorkspaceRepository workspaces;

    public PlanningController(PlanningApplicationService service, WorkspaceAccess contexts, WorkspaceRepository workspaces) {
        this.workspaces = workspaces;
        this.service = service;
        this.contexts = contexts;
    }

    @GetMapping("/context")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ContextResponse context(@RequestHeader(value = "X-Workspace", required = false) String key) {
        var space = contexts.membership(key);
        var context = space.context(contexts.userId());
        var plan = contexts.plan(space);
        return new ContextResponse(context.key(), context.name(), context.tenantId(), context.userId(),
                PlanningSettings.ZONE.getId(), workspaces.settings(context.tenantId()), space.role(), DemoFixtures.supports(context),
                plan.shared(), space.hasSharedPlan() && !space.role().equals("OWNER"), plan.writable(), workspaces.version(plan.data()));
    }

    @GetMapping("/plan-version")
    public WorkspaceRepository.PlanVersion version(@RequestHeader(value = "X-Workspace", required = false) String key) {
        return workspaces.version(contexts.readPlan(key));
    }

    @GetMapping("/tasks")
    public List<Task> tasks(@RequestHeader(value = "X-Workspace", required = false) String key) { return service.tasks(contexts.readPlan(key)); }

    @GetMapping("/tasks/{id}")
    public Task task(@RequestHeader(value = "X-Workspace", required = false) String key, @PathVariable long id) { return service.task(contexts.readPlan(key), id); }

    @PostMapping("/tasks")
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public Task createTask(@RequestHeader(value = "X-Workspace", required = false) String key, @Valid @RequestBody TaskRequest body) {
        // 1 čia tik laikinas validavimo ID; tikrą naujo įrašo ID priskiria duomenų bazė.
        return service.saveTask(contexts.editPlan(key), body.toTask(1), true);
    }

    @PutMapping("/tasks/{id}")
    @Transactional
    public Task updateTask(@RequestHeader(value = "X-Workspace", required = false) String key, @PathVariable long id, @Valid @RequestBody TaskRequest body) {
        DemoContext context = contexts.editPlan(key);
        service.task(context, id);
        return service.saveTask(context, body.toTask(id), false);
    }

    @DeleteMapping("/tasks/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTask(@RequestHeader(value = "X-Workspace", required = false) String key, @PathVariable long id) { service.deleteTask(contexts.editPlan(key), id); }

    @GetMapping("/availability")
    public List<Availability> availability(@RequestHeader(value = "X-Workspace", required = false) String key) { return service.availability(contexts.readPlan(key)); }

    @GetMapping("/availability/{id}")
    public Availability availability(@RequestHeader(value = "X-Workspace", required = false) String key, @PathVariable long id) { return service.availability(contexts.readPlan(key), id); }

    @PostMapping("/availability")
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public Availability createAvailability(@RequestHeader(value = "X-Workspace", required = false) String key, @Valid @RequestBody AvailabilityRequest body) {
        return service.saveAvailability(contexts.editPlan(key), body.toAvailability(1), true);
    }

    @PutMapping("/availability/{id}")
    @Transactional
    public Availability updateAvailability(@RequestHeader(value = "X-Workspace", required = false) String key, @PathVariable long id, @Valid @RequestBody AvailabilityRequest body) {
        DemoContext context = contexts.editPlan(key);
        service.availability(context, id);
        return service.saveAvailability(context, body.toAvailability(id), false);
    }

    @DeleteMapping("/availability/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAvailability(@RequestHeader(value = "X-Workspace", required = false) String key, @PathVariable long id) { service.deleteAvailability(contexts.editPlan(key), id); }

    @GetMapping("/schedule")
    public SavedSchedule schedule(@RequestHeader(value = "X-Workspace", required = false) String key) { return service.schedule(contexts.readPlan(key)); }

    @PostMapping("/plan")
    @Transactional
    public SavedSchedule plan(@RequestHeader(value = "X-Workspace", required = false) String key, @Valid @RequestBody PlanRequest body) {
        // Užduotys imamos iš serverio pagal kontekstą, o ne iš naršyklės pateikto svetimų ID sąrašo.
        return service.recalculate(contexts.editPlan(key), TimeInput.parse("planningStart", body.planningStart()), body.horizonDays());
    }

    @PostMapping("/demo/reset")
    public SavedSchedule reset(@RequestHeader(value = "X-Workspace", required = false) String key) { return service.resetDemo(contexts.resolve(key)); }

    /** Puslapiui skirta aktyvaus konteksto ir erdvės nustatymų išvestis. */
    public record ContextResponse(String key, String name, long tenantId, long userId, String timezone, PlanningSettings settings,
                                  String role, boolean demo, boolean sharedPlan, boolean canSwitchPlan, boolean canEditPlan,
                                  WorkspaceRepository.PlanVersion version) { }
    /** Vieno skaičiavimo parametrai; užduotys ir laisvas laikas jau saugomi duomenų bazėje. */
    public record PlanRequest(String planningStart, @NotNull(message = "nurodykite planavimo dienų skaičių") Integer horizonDays) { }
    /** Leidžiami intervalo JSON laukai, be klientui leidžiamos keisti savininko poros. */
    public record AvailabilityRequest(String start, String end) {
        Availability toAvailability(long id) { return new Availability(id, TimeInput.parse("start", start), TimeInput.parse("end", end)); }
    }
    /** Leidžiami užduoties JSON laukai; tekstinis prioritetas toTask metode tampa Java enum. */
    public record TaskRequest(String title, String deadline, String priority,
                              @NotNull(message = "nurodykite likusias minutes") Integer remainingMinutes,
                              @NotNull(message = "nurodykite atlikimo būseną") Boolean done) {
        Task toTask(long id) {
            Priority parsed;
            try { parsed = Priority.valueOf(priority == null ? "" : priority); }
            catch (IllegalArgumentException error) { throw new ValidationException("priority: pasirinkite LOW, MEDIUM arba HIGH."); }
            return new Task(id, title, TimeInput.parse("deadline", deadline), parsed, remainingMinutes, done);
        }
    }
}
