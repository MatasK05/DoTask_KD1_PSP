package lt.dotask;

import lt.dotask.domain.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SchedulingConfigurationTest {
    @ParameterizedTest
    @CsvSource({"default,1,2", "priority,2,1"})
    void selectsConfiguredOrder(String policy, long first, long second) {
        var spring = new ApplicationContextRunner().withUserConfiguration(SchedulingConfiguration.class);
        if (!policy.equals("default")) spring = spring.withPropertyValues("dotask.task-order=" + policy);
        var start = Instant.parse("2026-10-05T15:00:00Z");
        var end = start.plusSeconds(135 * 60);
        var tasks = List.of(
                new Task(1, "A", Instant.parse("2026-10-06T18:30:00Z"), Priority.LOW, 60, false),
                new Task(2, "B", Instant.parse("2026-10-07T18:30:00Z"), Priority.HIGH, 60, false));
        spring.run(context -> {
            var result = context.getBean(SchedulingService.class).calculate(tasks,
                    List.of(new Availability(1, start, end)), start, 3, PlanningSettings.defaults());
            assertThat(result.sessions()).containsExactly(new Session(first, start, start.plusSeconds(3600)),
                    new Session(second, start.plusSeconds(75 * 60), end));
        });
    }
}
