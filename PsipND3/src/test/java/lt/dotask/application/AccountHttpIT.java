package lt.dotask.application;

import com.fasterxml.jackson.databind.JsonNode;
import lt.dotask.persistence.WorkspaceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ContextConfiguration(initializers = TestDatabaseGuard.class)
class AccountHttpIT {
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired WorkspaceRepository workspaces;
    private static final String DEMO = "bandymas-test";
    private static final Map<String,Object> PLAN = Map.of("planningStart","2026-10-05T18:00","horizonDays",3);
    private static final Map<String,Object> TASK = Map.of("title","Mano darbas","remainingMinutes",60,
            "priority","LOW","deadline","2026-10-07T21:30","done", false);

    @Test
    void registrationMembershipAndRevocationUseLiveDatabase() {
        var name = "it-" + UUID.randomUUID();
        var credentials = Map.of("username", name, "password", "tik-bandyme-123");
        send(POST, "/auth/register", null, null, credentials, 201);
        long id = workspaces.accountId(name).orElseThrow();
        try {
            String hash = db.queryForObject("SELECT password_hash FROM app_account WHERE id=?", String.class, id);
            assertThat(hash).startsWith("$2").doesNotContain("tik-bandyme");
            send(POST, "/auth/register", null, null, credentials, 409);
            send(POST, "/auth/login", null, null, Map.of("username",name,"password","netinka"), 401);
            send(POST, "/auth/login", null, null, Map.of("username","nera-"+name,"password","netinka"), 401);
            String member = login(name, credentials.get("password"));
            assertThat(send(GET, "/workspaces", member, null, null, 200)).isEmpty();
            send(GET, "/tasks", member, "fakultetas", null, 403);
            String owner = login("fakultetas", DEMO);
            send(POST, "/members", owner, "fakultetas", Map.of("username",name), 204);
            assertThat(send(GET, "/workspaces", member, null, null, 200).findValuesAsText("key")).containsExactly("fakultetas");
            send(GET, "/tasks", member, "klubas", null, 403);
            send(POST, "/demo/reset", member, "fakultetas", null, 409);
            long task = send(POST, "/tasks", member, "fakultetas", TASK, 201).get("id").asLong();
            send(GET, "/tasks/" + task, owner, "fakultetas", null, 404);
            send(PUT, "/tasks/" + task, owner, "fakultetas", TASK, 404);
            send(DELETE, "/tasks/" + task, owner, "fakultetas", null, 404);
            send(POST, "/members", member, "fakultetas", Map.of("username","klubas"), 403);
            String clubOwner = login("klubas", DEMO);
            send(POST, "/members", clubOwner, "klubas", Map.of("username",name), 204);
            assertThat(send(GET, "/workspaces", member, null, null, 200).findValuesAsText("key"))
                    .containsExactly("fakultetas","klubas");
            assertThat(send(GET, "/tasks", member, "klubas", null, 200)).isEmpty();
            send(GET, "/tasks/" + task, member, "klubas", null, 404);
            send(DELETE, "/members/" + id, clubOwner, "klubas", null, 204);
            send(DELETE, "/members/" + id, owner, "fakultetas", null, 204);
            send(GET, "/tasks/" + task, member, "fakultetas", null, 403);
            send(DELETE, "/tasks/" + task, member, "fakultetas", null, 403);
            assertThat(db.queryForObject("SELECT title FROM task WHERE id=? AND owner_user_id=? AND tenant_id=1",
                    String.class, task,id)).isEqualTo("Mano darbas");
        } finally {
            db.update("DELETE FROM workspace_member WHERE user_id=?", id);
            db.update("DELETE FROM task WHERE owner_user_id=?", id);
            db.update("DELETE FROM demo_context WHERE user_id=?", id);
            db.update("DELETE FROM app_account WHERE id=?", id);
        }
    }

    @Test
    void personalSpaceIsPrivateAndCanBeOpenedAgain() {
        String name = "it-" + UUID.randomUUID();
        var credentials = Map.of("username", name, "password", "tik-bandyme-123");
        send(POST, "/auth/register", null, null, credentials, 201);
        long id = workspaces.accountId(name).orElseThrow();
        try {
            String token = login(name, credentials.get("password"));
            send(PUT, "/workspaces/personal", null, null, null, 401);
            var space = send(PUT, "/workspaces/personal", token, null, null, 200);
            String key = space.required("key").asText();
            assertThat(space.required("role").asText()).isEqualTo("OWNER");
            assertThat(send(GET, "/tasks", token, key, null, 200)).isEmpty();
            long task = send(POST, "/tasks", token, key, TASK, 201).required("id").asLong();
            assertThat(send(PUT, "/workspaces/personal", token, null, null, 200)).isEqualTo(space);
            assertThat(send(GET, "/workspaces", token, null, null, 200)).hasSize(1);
            send(GET, "/tasks/" + task, login("fakultetas", DEMO), key, null, 403);
            send(GET, "/tasks/" + task, token, key, null, 200);
        } finally {
            db.update("DELETE FROM workspace_member WHERE user_id=?", id);
            db.update("DELETE FROM task WHERE owner_user_id=?", id);
            db.update("DELETE FROM demo_context WHERE user_id=?", id);
            db.update("DELETE FROM workspace WHERE workspace_key=?", "asmenine-" + id);
            db.update("DELETE FROM app_account WHERE id=?", id);
        }
    }

    @Test
    void ownerLimitsChangeOnlyFacultyPlans() {
        String owner = login("fakultetas", DEMO), member = login("narys", DEMO), club = login("klubas", DEMO);
        var defaults = limits(180);
        send(PUT, "/settings", owner, "fakultetas", defaults, 204);
        send(POST, "/demo/reset", owner, "fakultetas", null, 200);
        var other = send(POST, "/demo/reset", club, "klubas", null, 200);
        try {
            send(POST, "/plan", member, "fakultetas", PLAN, 200);
            send(PUT, "/settings", member, "fakultetas", limits(120), 403);
            send(PUT, "/settings", owner, "klubas", limits(120), 403);
            send(PUT, "/settings", owner, "fakultetas", limits(121), 400);
            assertThat(send(GET, "/schedule", member, "fakultetas", null, 200).get("stale").asBoolean()).isFalse();
            assertThat(workspaces.settings(1).dailyLimitMinutes()).isEqualTo(180);
            send(PUT, "/settings", owner, "fakultetas", limits(120), 204);
            assertThat(send(GET, "/schedule", member, "fakultetas", null, 200).get("stale").asBoolean()).isTrue();
            assertThat(send(GET, "/schedule", owner, "fakultetas", null, 200).get("stale").asBoolean()).isTrue();
            var plan = send(POST, "/plan", owner, "fakultetas", PLAN, 200);
            assertThat(plan.get("sessions").findValuesAsText("taskId")).containsExactly("102","101");
            assertThat(plan.get("sessions").findValuesAsText("start")).containsExactly("2026-10-05T15:00:00Z","2026-10-06T15:00:00Z");
            assertThat(plan.get("sessions").findValuesAsText("end")).containsExactly("2026-10-05T17:00:00Z","2026-10-06T17:00:00Z");
            assertThat(plan.get("unscheduled").findValuesAsText("minutes")).containsExactly("120","0");
            assertThat(send(GET, "/schedule", club, "klubas", null, 200)).isEqualTo(other);
            assertThat(send(POST, "/plan", club, "klubas", PLAN, 200)).isEqualTo(other);
            assertThat(workspaces.settings(2).dailyLimitMinutes()).isEqualTo(180);
            assertThat(other.at("/sessions/0/start").asText()).isEqualTo("2026-10-06T14:00:00Z");
            assertThat(other.at("/sessions/0/end").asText()).isEqualTo("2026-10-06T15:30:00Z");
        } finally {
            send(PUT, "/settings", owner, "fakultetas", defaults, 204);
            send(POST, "/plan", owner, "fakultetas", PLAN, 200);
        }
    }

    @Test
    void demoHeaderAloneCannotSelectAnIdentity() {
        var headers = new HttpHeaders();
        headers.set("X-Demo-Context", "fakultetas");
        var result = http.exchange("/api/tasks", GET, new HttpEntity<>(headers), String.class);
        assertThat(result.getStatusCode().value()).isEqualTo(401);
        send(POST, "/plan", "negaliojantis", "fakultetas", PLAN, 401);
    }

    private Map<String,Integer> limits(int daily) {
        return Map.of("sessionMaxMinutes",120,"breakMinutes",15,"dailyLimitMinutes",daily);
    }

    private String login(String username, String password) {
        return send(POST, "/auth/login", null, null, Map.of("username", username, "password", password), 200).required("token").asText();
    }

    private JsonNode send(HttpMethod method, String path, String token, String key, Object body, int expected) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) headers.setBearerAuth(token);
        if (key != null) headers.set("X-Workspace", key);
        var result = http.exchange("/api" + path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertThat(result.getStatusCode().value()).as("%s %s", method, path).isEqualTo(expected);
        return result.getBody();
    }
}
