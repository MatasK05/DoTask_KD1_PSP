package lt.dotask.application;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.regex.Pattern;

/** Prieš Spring kuriant lenteles patikrina, kurią bazę naudos integraciniai testai. */
public class TestDatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private static final String TEST_DATABASE = "dotask_test";
    private static final String H2_MEMORY_PREFIX = "jdbc:h2:mem:" + TEST_DATABASE + ";";
    private static final Pattern POSTGRES_TEST_URL =
            Pattern.compile("jdbc:postgresql://[^/]+/" + TEST_DATABASE + "(?:\\?.*)?");

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String databaseUrl = context.getEnvironment().getProperty("spring.datasource.url", "");
        if (isTestDatabase(databaseUrl)) {
            return;
        }
        throw new IllegalStateException("Testams leidžiama tik atskira dotask_test bazė; programos bazė nebus keičiama.");
    }

    private static boolean isTestDatabase(String url) {
        // Po bazės pavadinimo leidžiami JDBC parametrai. Vien pavadinimo pradžios sutapti neužtenka.
        return url.startsWith(H2_MEMORY_PREFIX) || POSTGRES_TEST_URL.matcher(url).matches();
    }
}
