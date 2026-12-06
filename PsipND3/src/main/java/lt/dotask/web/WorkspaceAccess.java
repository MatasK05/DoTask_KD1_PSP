package lt.dotask.web;

import jakarta.servlet.http.HttpServletRequest;
import lt.dotask.application.DemoContext;
import lt.dotask.application.WorkspaceService;
import lt.dotask.persistence.WorkspaceRepository.Space;
import org.springframework.stereotype.Component;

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
}
