package lt.dotask;

import lt.dotask.domain.SchedulingService;
import lt.dotask.domain.TaskComparators;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SchedulingConfiguration {
    @Bean
    SchedulingService schedulingService(@Value("${dotask.task-order:deadline}") String order) {
        // Politiką parenkame kuriant Spring komponentą. Tas pats planuoklis abiem eilėms taiko tas pačias laiko ribas.
        return new SchedulingService(switch (order) {
            case "deadline" -> TaskComparators.deadlineFirst();
            case "priority" -> TaskComparators.priorityFirst();
            default -> throw new IllegalArgumentException("Nežinoma užduočių eilė: " + order);
        });
    }
}
