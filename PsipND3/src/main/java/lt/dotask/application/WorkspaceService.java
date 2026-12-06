package lt.dotask.application;

import lt.dotask.domain.PlanningSettings;
import lt.dotask.domain.SchedulingService;
import lt.dotask.domain.ValidationException;
import lt.dotask.persistence.PlanningRepository;
import lt.dotask.persistence.WorkspaceRepository;
import lt.dotask.persistence.WorkspaceRepository.Space;
import lt.dotask.security.AccountService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@Transactional
public class WorkspaceService {
    private final WorkspaceRepository workspaces;
    private final PlanningRepository planning;
    public WorkspaceService(WorkspaceRepository workspaces, PlanningRepository planning) {
        this.workspaces = workspaces;
        this.planning = planning;
    }

    public Space membership(long userId, String key) {
        return membership(userId, key, false);
    }

    public Space membership(long userId, String key, boolean forPlanEdit) {
        if (key == null || key.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "X-Workspace: pasirinkite darbo erdvę.");
        var space = forPlanEdit ? workspaces.lockMembership(userId, key) : workspaces.membership(userId, key);
        return space.orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Neturite prieigos prie šios darbo erdvės."));
    }

    public Space personalSpace(long userId) {
        // Abu klientai tą pačią paskyrą gali atidaryti vienu metu.
        String username = workspaces.lockAccount(userId);
        String key = "asmenine-" + userId;
        return workspaces.membership(userId, key).orElseGet(() -> createOwnedSpace(
                new DemoContext(key, username + " · asmeninė erdvė", workspaces.nextWorkspaceId(), userId)));
    }

    public Space createSpace(long userId, String input) {
        String name = input == null ? "" : input.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 100 || name.indexOf(0) >= 0) {
            throw new ValidationException("Įrašykite erdvės pavadinimą (1–100 simbolių).");
        }
        long id = workspaces.nextWorkspaceId();
        return createOwnedSpace(new DemoContext("erdve-" + id, name, id, userId));
    }

    private Space createOwnedSpace(DemoContext context) {
        workspaces.insertWorkspace(context, context.userId());
        planning.createContext(context);
        workspaces.add(context, "OWNER");
        return new Space(context.tenantId(), context.key(), context.name(), "OWNER", context.userId(), false);
    }

    // Teisę keisti erdvę lemia dabartinė narystė DB, todėl ją tikriname ir turint galiojantį žetoną.
    private Space requireOwner(DemoContext actor) {
        workspaces.lock(actor.tenantId());
        var space = membership(actor.userId(), actor.key());
        if (!space.role().equals("OWNER")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Veiksmą gali atlikti tik erdvės savininkas.");
        return space;
    }

    public void settings(DemoContext actor, PlanningSettings settings) {
        requireOwner(actor);
        SchedulingService.validateSettings(settings);
        workspaces.updateSettings(actor.tenantId(), settings);
    }

    @Transactional(readOnly = true)
    public List<WorkspaceRepository.Member> members(long userId, String key) {
        return workspaces.members(membership(userId, key).tenantId());
    }

    public void addMember(DemoContext actor, String username) {
        Space space = requireOwner(actor);
        long userId = workspaces.accountId(AccountService.username(username)).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Registruota paskyra nerasta."));
        if (workspaces.membership(userId, space.key()).isPresent()) return;
        var context = space.context(userId);
        if (!planning.contextExists(context)) planning.createContext(context);
        workspaces.add(context, "MEMBER");
        workspaces.membersChanged(space.tenantId());
    }

    public void removeMember(DemoContext actor, long userId) {
        requireOwner(actor);
        if (workspaces.removeMember(actor.tenantId(), userId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Šalinama narystė nerasta.");
        }
        workspaces.membersChanged(actor.tenantId());
    }

    public void setEditPermission(DemoContext actor, long memberId, boolean allowed) {
        Space space = requireOwner(actor);
        if (!space.hasSharedPlan()) throw new ValidationException("Šioje erdvėje naudojami asmeniniai planai.");
        if (workspaces.setEditPermission(space.tenantId(), memberId, allowed) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Erdvės narys nerastas.");
        }
        workspaces.membersChanged(space.tenantId());
    }
}
