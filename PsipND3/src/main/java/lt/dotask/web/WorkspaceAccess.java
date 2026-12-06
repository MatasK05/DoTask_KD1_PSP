package lt.dotask.web;

import jakarta.servlet.http.HttpServletRequest;
import lt.dotask.application.DemoContext;
import lt.dotask.application.WorkspaceService;
import lt.dotask.persistence.WorkspaceRepository.Space;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class WorkspaceAccess {
    private final HttpServletRequest request;
    private final WorkspaceService service;

    public WorkspaceAccess(HttpServletRequest request, WorkspaceService service) {
        this.request = request;
        this.service = service;
    }

    public long userId() { return Long.parseLong(request.getUserPrincipal().getName()); }
    public Space membership(String key) { return service.membership(userId(), key); }
    public DemoContext resolve(String key) { return membership(key).context(userId()); }

    public record PlanAccess(DemoContext data, boolean shared, boolean writable) { }

    public PlanAccess plan(Space space) {
        String view = request.getHeader("X-Plan-View");
        if (view != null && !view.equals("personal") && !view.equals("workspace")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nežinomas plano rodinys.");
        }
        boolean shared = space.hasSharedPlan() && !"personal".equals(view);
        long dataOwner = shared ? space.planOwnerId() : userId();
        return new PlanAccess(space.context(dataOwner), shared, !shared || space.mayEditSharedPlan());
    }

    public DemoContext readPlan(String key) { return plan(membership(key)).data(); }

    public DemoContext editPlan(String key) {
        // Narystės užraktas galioja iki įrašo išsaugojimo, net jei tuo metu savininkas atšaukia leidimą.
        var plan = plan(service.membership(userId(), key, true));
        if (!plan.writable()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Šios erdvės planą galite tik peržiūrėti.");
        return plan.data();
    }
}
