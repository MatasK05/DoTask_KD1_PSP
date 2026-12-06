package lt.dotask.application;

import lt.dotask.persistence.PlanningRepository;
import lt.dotask.persistence.WorkspaceRepository;
import lt.dotask.security.AccountService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import static lt.dotask.application.DemoFixtures.CLUB;
import static lt.dotask.application.DemoFixtures.FACULTY;

@Component
public class DemoInitializer implements ApplicationRunner {
    private final PlanningApplicationService planning;
    private final PlanningRepository contexts;
    private final WorkspaceRepository spaces;
    private final AccountService accounts;
    private final String demoPassword;

    public DemoInitializer(PlanningApplicationService planning, PlanningRepository contexts, WorkspaceRepository spaces,
                           AccountService accounts, @Value("${dotask.demo-password}") String demoPassword) {
        this.planning = planning;
        this.contexts = contexts;
        this.spaces = spaces;
        this.accounts = accounts;
        this.demoPassword = demoPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        boolean facultyCreated = spaces.seedWorkspace(FACULTY);
        boolean clubCreated = spaces.seedWorkspace(CLUB);
        accounts.seedAccount(FACULTY.userId(), "fakultetas", demoPassword);
        accounts.seedAccount(CLUB.userId(), "klubas", demoPassword);
        boolean memberCreated = accounts.seedAccount(33, "narys", demoPassword);
        planning.initializeDemo();
        if (facultyCreated) spaces.add(FACULTY, "OWNER");
        if (clubCreated) spaces.add(CLUB, "OWNER");
        // Pašalintos narystės pakartotinis paleidimas neatkuria.
        if (memberCreated) {
            var member = new DemoContext(FACULTY.key(), FACULTY.name(), FACULTY.tenantId(), 33);
            contexts.createContext(member);
            spaces.add(member, "MEMBER");
        }
    }
}
