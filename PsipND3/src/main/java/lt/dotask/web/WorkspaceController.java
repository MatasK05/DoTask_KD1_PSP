package lt.dotask.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lt.dotask.application.WorkspaceService;
import lt.dotask.domain.PlanningSettings;
import lt.dotask.persistence.WorkspaceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class WorkspaceController {
    private final WorkspaceAccess access;
    private final WorkspaceService service;
    private final WorkspaceRepository repository;

    public WorkspaceController(WorkspaceAccess access, WorkspaceService service, WorkspaceRepository repository) {
        this.access = access;
        this.service = service;
        this.repository = repository;
    }

    @GetMapping("/workspaces")
    public List<WorkspaceRepository.Space> spaces() { return repository.spaces(access.userId()); }

    @PutMapping("/workspaces/personal")
    public WorkspaceRepository.Space personalSpace() { return service.personalSpace(access.userId()); }

    @PutMapping("/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void settings(@RequestHeader(value = "X-Workspace", required = false) String key, @Valid @RequestBody Limits limits) {
        service.settings(access.resolve(key), new PlanningSettings(limits.sessionMaxMinutes(), limits.breakMinutes(), limits.dailyLimitMinutes()));
    }

    @GetMapping("/members")
    public List<WorkspaceRepository.Member> members(@RequestHeader(value = "X-Workspace", required = false) String key) {
        return service.members(access.resolve(key));
    }

    @PostMapping("/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@RequestHeader(value = "X-Workspace", required = false) String key, @RequestBody Member input) {
        service.addMember(access.resolve(key), input.username());
    }

    @DeleteMapping("/members/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@RequestHeader(value = "X-Workspace", required = false) String key, @PathVariable long id) {
        service.removeMember(access.resolve(key), id);
    }

    public record Limits(@NotNull Integer sessionMaxMinutes, @NotNull Integer breakMinutes, @NotNull Integer dailyLimitMinutes) { }
    public record Member(String username) { }
}
