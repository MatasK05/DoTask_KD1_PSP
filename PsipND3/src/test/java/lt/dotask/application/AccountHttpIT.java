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

import java.util.ArrayList;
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
            send(GET, "/members", member, "fakultetas", null, 403);
            String owner = login("fakultetas", DEMO);
            send(POST, "/members", owner, "fakultetas", Map.of("username",name), 204);
            var roster = send(GET, "/members", member, "fakultetas", null, 200);
            assertThat(roster).isEqualTo(send(GET, "/members", owner, "fakultetas", null, 200));
            assertThat(roster.findValuesAsText("username")).contains("fakultetas", name);
            send(DELETE, "/members/" + id, member, "fakultetas", null, 403);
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
            send(GET, "/members", member, "fakultetas", null, 403);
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
    void memberCanCreateTwoOwnedSpacesAndSwitchBetweenAllMemberships() {
        String member = login("narys", DEMO);
        Map<String,String> input = Map.of("name", "  Projekto grupė  ");
        var created = new ArrayList<Long>();
        try {
            send(POST, "/workspaces", null, null, input, 401);
            send(POST, "/workspaces", member, null, Map.of("name", "  "), 400);
            send(POST, "/workspaces", member, null, Map.of("name", "x".repeat(101)), 400);
            var first = send(POST, "/workspaces", member, "fakultetas", input, 201);
            created.add(first.required("tenantId").asLong());
            assertThat(first.required("name").asText()).isEqualTo("Projekto grupė");
            assertThat(first.required("role").asText()).isEqualTo("OWNER");
            String firstKey = first.required("key").asText();
            var second = send(POST, "/workspaces", member, firstKey, Map.of("name","Projektavimas"), 201);
            created.add(second.required("tenantId").asLong());
            String secondKey = second.required("key").asText();
            assertThat(secondKey).isNotEqualTo(firstKey);
            assertThat(send(GET, "/workspaces", member, null, null, 200).findValuesAsText("key"))
                    .contains("fakultetas", firstKey, secondKey).doesNotContain("klubas");
            assertThat(send(GET, "/members", member, secondKey, null, 200).findValuesAsText("username"))
                    .containsExactly("narys");
            send(POST, "/tasks", member, firstKey, TASK, 201);
            assertThat(send(GET, "/tasks", member, secondKey, null, 200)).isEmpty();
            assertThat(send(GET, "/tasks", member, firstKey, null, 200)).hasSize(1);
            String colleague = login("klubas", DEMO);
            send(GET, "/members", colleague, firstKey, null, 403);
            send(POST, "/members", member, firstKey, Map.of("username","klubas"), 204);
            assertThat(send(GET, "/members", colleague, firstKey, null, 200).findValuesAsText("username"))
                    .containsExactlyInAnyOrder("narys", "klubas");
            assertThat(send(GET, "/tasks", colleague, firstKey, null, 200)).isEqualTo(send(GET, "/tasks", member, firstKey, null, 200));
            send(GET, "/members", colleague, secondKey, null, 403);
        } finally {
            for (long tenantId : created) {
                db.update("DELETE FROM task WHERE tenant_id=?", tenantId);
                db.update("DELETE FROM workspace_member WHERE tenant_id=?", tenantId);
                db.update("DELETE FROM demo_context WHERE tenant_id=?", tenantId);
                db.update("DELETE FROM workspace WHERE id=?", tenantId);
            }
        }
    }

    @Test
    void invitedMemberSeesExistingPlanAndOnlyEditsWhileOwnerGrantsPermission() {
        String ownerName = "it-" + UUID.randomUUID();
        send(POST, "/auth/register", null, null, Map.of("username", ownerName, "password", "tik-bandyme-123"), 201);
        String owner = login(ownerName, "tik-bandyme-123"), guest = login("narys", DEMO);
        var space = send(PUT, "/workspaces/personal", owner, null, null, 200);
        long tenant = space.required("tenantId").asLong();
        long ownerId = workspaces.accountId(ownerName).orElseThrow(), guestId = workspaces.accountId("narys").orElseThrow();
        String key = space.required("key").asText(), permission = "/members/" + guestId + "/permission";
        var interval = Map.of("start", "2026-10-05T18:00", "end", "2026-10-05T19:00");
        try {
            long task = send(POST, "/tasks", owner, key, TASK, 201).required("id").asLong();
            long slot = send(POST, "/availability", owner, key, interval, 201).required("id").asLong();
            var schedule = send(POST, "/plan", owner, key, PLAN, 200);
            assertThat(schedule.required("sessions")).hasSize(1);
            send(GET, "/schedule", guest, key, null, 403);
            send(POST, "/members", owner, key, Map.of("username", "narys"), 204);
            var context = send(GET, "/context", guest, key, null, 200);
            assertThat(context.required("userId").asLong()).isEqualTo(guestId);
            assertThat(context.required("sharedPlan").asBoolean()).isTrue();
            assertThat(context.required("canEditPlan").asBoolean()).isFalse();
            assertThat(send(GET, "/plan-version", owner, key, null, 200)).isEqualTo(context.required("version"));
            assertThat(send(GET, "/tasks", guest, key, null, 200)).isEqualTo(send(GET, "/tasks", owner, key, null, 200));
            assertThat(send(GET, "/availability", guest, key, null, 200)).isEqualTo(send(GET, "/availability", owner, key, null, 200));
            assertThat(send(GET, "/schedule", guest, key, null, 200)).isEqualTo(schedule);
            for (var method : new HttpMethod[]{PUT, DELETE}) {
                send(method, "/tasks/" + task, guest, key, method == PUT ? TASK : null, 403);
                send(method, "/availability/" + slot, guest, key, method == PUT ? interval : null, 403);
            }
            send(POST, "/tasks", guest, key, TASK, 403);
            send(POST, "/availability", guest, key, interval, 403);
            send(POST, "/plan", guest, key, PLAN, 403);
            send(PUT, permission, guest, key, Map.of("canEditPlan", true), 403);
            send(PUT, "/members/" + ownerId + "/permission", owner, key, Map.of("canEditPlan", false), 404);
            send(PUT, permission, owner, key, Map.of("canEditPlan", true), 204);
            assertThat(send(GET, "/plan-version", guest, key, null, 200).required("members").asLong())
                    .isGreaterThan(context.at("/version/members").asLong());
            assertThat(send(GET, "/context", guest, key, null, 200).required("canEditPlan").asBoolean()).isTrue();
            send(PUT, "/settings", guest, key, limits(120), 403);
            send(PUT, permission, guest, key, Map.of("canEditPlan", true), 403);

            var edited = new java.util.HashMap<>(TASK);
            edited.put("title", "Bendras darbas");
            send(PUT, "/tasks/" + task, guest, key, edited, 200);
            assertThat(send(GET, "/plan-version", owner, key, null, 200).required("plan").asLong())
                    .isGreaterThan(context.at("/version/plan").asLong());
            assertThat(send(GET, "/tasks/" + task, owner, key, null, 200).required("title").asText()).isEqualTo("Bendras darbas");
            send(PUT, "/availability/" + slot, guest, key, interval, 200);
            assertThat(send(POST, "/plan", guest, key, PLAN, 200)).isEqualTo(send(GET, "/schedule", owner, key, null, 200));
            long extra = send(POST, "/tasks", guest, key, TASK, 201).required("id").asLong();
            send(DELETE, "/tasks/" + extra, guest, key, null, 204);
            send(DELETE, "/availability/" + slot, guest, key, null, 204);

            var groupVersion = send(GET, "/plan-version", owner, key, null, 200);
            long ownTask = send(POST, "/tasks", guest, key, "personal", TASK, 201).required("id").asLong();
            assertThat(send(GET, "/plan-version", owner, key, null, 200)).isEqualTo(groupVersion);
            send(GET, "/tasks/" + ownTask, owner, key, null, 404);
            send(GET, "/tasks/" + task, guest, key, "personal", null, 404);
            send(PUT, permission, owner, key, Map.of("canEditPlan", false), 204);
            send(DELETE, "/tasks/" + task, guest, key, null, 403);
            send(GET, "/tasks/" + task, guest, key, null, 200);
            send(DELETE, "/members/" + guestId, owner, key, null, 204);
            send(GET, "/schedule", guest, key, null, 403);
            send(GET, "/plan-version", guest, key, null, 403);
            send(GET, "/tasks/" + ownTask, guest, key, "personal", null, 403);
        } finally {
            db.update("DELETE FROM task WHERE tenant_id=?", tenant);
            db.update("DELETE FROM availability WHERE tenant_id=?", tenant);
            db.update("DELETE FROM workspace_member WHERE tenant_id=?", tenant);
            db.update("DELETE FROM demo_context WHERE tenant_id=?", tenant);
            db.update("DELETE FROM workspace WHERE id=?", tenant);
            db.update("DELETE FROM app_account WHERE id=?", ownerId);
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
        return send(method, path, token, key, null, body, expected);
    }

    private JsonNode send(HttpMethod method, String path, String token, String key, String planView, Object body, int expected) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) headers.setBearerAuth(token);
        if (key != null) headers.set("X-Workspace", key);
        if (planView != null) headers.set("X-Plan-View", planView);
        var result = http.exchange("/api" + path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertThat(result.getStatusCode().value()).as("%s %s", method, path).isEqualTo(expected);
        return result.getBody();
    }
}
