package lt.dotask.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lt.dotask.domain.Availability;
import lt.dotask.domain.Priority;
import lt.dotask.domain.Session;
import lt.dotask.domain.Task;
import lt.dotask.persistence.PlanningRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static lt.dotask.application.DemoFixtures.CLUB;
import static lt.dotask.application.DemoFixtures.CONTEXTS;
import static lt.dotask.application.DemoFixtures.FACULTY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MockMvc perduoda užklausą tikram Spring valdikliui. Išsaugojimą tikriname iš naujo perskaitydami duomenis. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ContextConfiguration(initializers = TestDatabaseGuard.class)
class PlanningApiIT {
    // Tos pačios antraštės reikšmės, kurias siunčia naršyklė pasirinkus darbo erdvę.
    private static final String FACULTY_KEY = "fakultetas";
    private static final String CLUB_KEY = "klubas";
    private static final String CONTEXT_HEADER = "X-Workspace";
    private static final int FIRST_GENERATED_ID = 10000;
    private static final String SCHEDULE = "/api/schedule";
    private static final String PLAN = "/api/plan";
    private static final String TASKS = "/api/tasks";
    private static final String AVAILABILITY = "/api/availability";
    private static final String RESET = "/api/demo/reset";
    private static final String FACULTY_TASK = "/api/tasks/101";
    private static final String CLUB_TASK = "/api/tasks/201";
    private static final String FACULTY_INTERVAL = "/api/availability/1001";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private PlanningApplicationService service;
    @Autowired private JdbcTemplate jdbc;
    @MockitoSpyBean private PlanningRepository repository;

    @BeforeEach
    void restoreDedicatedFixtures() {
        reset(repository);
        for (DemoContext context : CONTEXTS) {
            removeGeneratedRecords(context);
            service.resetDemo(context);
        }
    }

    private void removeGeneratedRecords(DemoContext context) {
        // Demo atkūrimas saugo papildomus įrašus. Pašaliname tik šio savininko testuose sukurtas eilutes.
        jdbc.update("DELETE FROM task WHERE tenant_id=? AND owner_user_id=? AND id>=?",
                context.tenantId(), context.userId(), FIRST_GENERATED_ID);
        jdbc.update("DELETE FROM availability WHERE tenant_id=? AND owner_user_id=? AND id>=?",
                context.tenantId(), context.userId(), FIRST_GENERATED_ID);
    }

    /** Perskaičiavus tikriname išsaugotą grafiką, o sukėlus klaidą lyginame jį su ankstesne kopija. */
    @Nested
    class SchedulePersistence {
        @Test
        void baseExampleIsPersistedExactlyAndRepeatedCalculationDoesNotAppendOrCompleteWork() throws Exception {
            JsonNode first = send(FACULTY_KEY, post(PLAN), planInput(), 200);

            // API grąžina UTC. Spalio 5 d. 18:00 Vilniuje atitinka 15:00 UTC.
            assertThat(first.required("sessions")).isEqualTo(json.readTree("""
                    [{"taskId":102,"start":"2026-10-05T15:00:00Z","end":"2026-10-05T17:00:00Z"},
                     {"taskId":101,"start":"2026-10-05T17:15:00Z","end":"2026-10-05T18:15:00Z"},
                     {"taskId":101,"start":"2026-10-06T15:00:00Z","end":"2026-10-06T17:00:00Z"},
                     {"taskId":101,"start":"2026-10-06T17:15:00Z","end":"2026-10-06T18:15:00Z"}]
                    """));
            assertThat(first.required("unscheduled")).isEqualTo(json.readTree("""
                    [{"taskId":101,"minutes":0,"reasons":[]},{"taskId":102,"minutes":0,"reasons":[]}]
                    """));

            assertThat(send(FACULTY_KEY, post(PLAN), planInput(), 200)).isEqualTo(first);
            assertThat(send(FACULTY_KEY, get(SCHEDULE), 200)).isEqualTo(first);
            assertThat(service.task(FACULTY, 101).remainingMinutes()).isEqualTo(240);
            assertThat(service.task(FACULTY, 102).done()).isFalse();
        }

        @Test
        void removingSecondDayProduces180UnscheduledMinutes() throws Exception {
            SavedSchedule clubBefore = service.schedule(CLUB);
            send(FACULTY_KEY, delete("/api/availability/1002"), 204);
            assertThat(service.schedule(FACULTY).stale()).isTrue();

            JsonNode result = send(FACULTY_KEY, post(PLAN), planInput(), 200);

            assertThat(result.required("sessions").size()).isEqualTo(2);
            assertThat(result.requiredAt("/sessions/0/taskId").asInt()).isEqualTo(102);
            assertThat(result.requiredAt("/sessions/1/start").asText()).isEqualTo("2026-10-05T17:15:00Z");
            assertThat(result.requiredAt("/unscheduled/0/minutes").asInt()).isEqualTo(180);
            assertThat(result.requiredAt("/unscheduled/1/minutes").asInt()).isZero();
            assertThat(result.requiredAt("/unscheduled/0/reasons").toString()).contains("prieinamumo");
            assertThat(service.schedule(CLUB)).isEqualTo(clubBefore);
        }

        @Test
        void invalidEditAndInvalidCalculationLeaveExactSavedScheduleUnchanged() throws Exception {
            JsonNode saved = send(FACULTY_KEY, get(SCHEDULE), 200);
            Task original = service.task(FACULTY, 101);

            JsonNode error = send(FACULTY_KEY, put(FACULTY_TASK), taskInput().put("remainingMinutes", -15), 400);
            assertThat(error.required("message").asText()).contains("Likusi trukm", "15");
            assertThat(service.task(FACULTY, 101)).isEqualTo(original);
            assertThat(send(FACULTY_KEY, get(SCHEDULE), 200)).isEqualTo(saved);

            send(FACULTY_KEY, post(PLAN), planInput().put("horizonDays", 31), 400);
            assertThat(send(FACULTY_KEY, get(SCHEDULE), 200)).isEqualTo(saved);
        }

        @Test
        void invalidStoredDurationPreventsReplacingTheSavedSchedule() throws Exception {
            JsonNode saved = send(FACULTY_KEY, get(SCHEDULE), 200);
            // SQL leidžia paruošti būseną, kurios užduoties redagavimo forma nepriimtų.
            jdbc.update("UPDATE task SET remaining_minutes=-15 WHERE id=101 AND tenant_id=1 AND owner_user_id=11");

            send(FACULTY_KEY, post(PLAN), planInput(), 400);

            assertThat(send(FACULTY_KEY, get(SCHEDULE), 200)).isEqualTo(saved);
        }

        @Test
        void failedReplacementRollsBackDeletionInsertionAndMetadata() {
            SavedSchedule before = service.schedule(FACULTY);
            // Klaida po tikro SQL įrašymo parodo, ar transakcija atšaukia ir jau atliktus pakeitimus.
            doAnswer(call -> {
                call.callRealMethod();
                throw new IllegalStateException("Valdomas įrašymo sutrikimas teste");
            }).when(repository).replaceSchedule(eq(FACULTY), any(), anyInt(), any());

            assertThatThrownBy(() -> service.recalculate(FACULTY, DemoFixtures.START.plusSeconds(3600), 2))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Valdomas įrašymo sutrikimas teste");
            assertThat(service.schedule(FACULTY)).isEqualTo(before);
        }

        @Test
        void completedTaskWithZeroMinutesIsOmittedFromBothResultLists() throws Exception {
            ObjectNode completed = taskInput().put("remainingMinutes", 0).put("done", true);
            send(FACULTY_KEY, put(FACULTY_TASK), completed, 200);

            JsonNode result = send(FACULTY_KEY, post(PLAN), planInput(), 200);

            assertThat(result.required("sessions").findValuesAsText("taskId")).containsExactly("102");
            assertThat(result.required("unscheduled").findValuesAsText("taskId")).containsExactly("102");
        }
    }

    /** Tą patį įrašo ID tikriname skirtingų savininkų vardu. */
    @Nested
    class Ownership {
        @Test
        void foreignTaskCannotBeReadUpdatedOrDeletedThroughHttp() throws Exception {
            JsonNode clubBefore = send(CLUB_KEY, get(CLUB_TASK), 200);

            JsonNode missing = send(FACULTY_KEY, get(CLUB_TASK), 404);
            assertThat(missing.toString()).doesNotContain("Klubo renginio planas");
            send(FACULTY_KEY, put(CLUB_TASK), taskInput(), 404);
            send(FACULTY_KEY, delete(CLUB_TASK), 404);

            // Savininkas dar kartą perskaito tą patį įrašą po visų trijų atmestų veiksmų.
            assertThat(send(CLUB_KEY, get(CLUB_TASK), 200)).isEqualTo(clubBefore);
            assertThat(send(FACULTY_KEY, get(TASKS), 200).findValuesAsText("id")).containsExactly("101", "102");
            assertThat(send(CLUB_KEY, get(TASKS), 200).findValuesAsText("id")).containsExactly("201");
        }

        @Test
        void foreignAvailabilityAndSchedulesAreScopedAndResetDoesNotTouchOtherClient() throws Exception {
            SavedSchedule clubBefore = service.schedule(CLUB);
            List<Availability> intervalsBefore = service.availability(CLUB);
            String clubInterval = "/api/availability/2001";

            assertIntervalIsInaccessible(FACULTY_KEY, clubInterval, intervalInput("2026-10-05T18:00", "2026-10-05T19:00"));
            assertThat(send(FACULTY_KEY, get(AVAILABILITY), 200).findValuesAsText("id")).containsExactly("1001", "1002");
            JsonNode facultySchedule = send(FACULTY_KEY, get(SCHEDULE), 200);
            assertThat(facultySchedule.required("sessions").findValuesAsText("taskId")).containsOnly("101", "102");

            send(FACULTY_KEY, post(RESET), 200);
            assertThat(service.schedule(CLUB)).isEqualTo(clubBefore);
            assertThat(service.availability(CLUB)).isEqualTo(intervalsBefore);
        }

        @Test
        void customRecordsAreOwnedAndSafeResetRefusesToDeleteThem() throws Exception {
            JsonNode task = send(FACULTY_KEY, post(TASKS), taskInput(), 201);
            long taskId = task.required("id").asLong();
            assertThat(taskId).isGreaterThanOrEqualTo(FIRST_GENERATED_ID);
            String taskPath = TASKS + "/" + taskId;
            send(CLUB_KEY, get(taskPath), 404);

            ObjectNode input = intervalInput("2026-10-08T18:00", "2026-10-08T19:00");
            JsonNode interval = send(FACULTY_KEY, post(AVAILABILITY), input, 201);
            String intervalPath = AVAILABILITY + "/" + interval.required("id").asLong();
            SavedSchedule before = service.schedule(FACULTY);

            send(FACULTY_KEY, post(RESET), 409);
            assertThat(send(FACULTY_KEY, get(taskPath), 200)).isEqualTo(task);
            assertThat(send(FACULTY_KEY, get(intervalPath), 200)).isEqualTo(interval);
            assertThat(service.schedule(FACULTY)).isEqualTo(before);

            send(FACULTY_KEY, delete(intervalPath), 204);
            send(FACULTY_KEY, get(intervalPath), 404);
            send(FACULTY_KEY, delete(taskPath), 204);
            send(FACULTY_KEY, post(RESET), 200);
        }

        @Test
        void onlyOwnerCanEditNewAvailability() throws Exception {
            ObjectNode input = intervalInput("2026-10-08T18:00", "2026-10-08T19:00");
            JsonNode created = send(FACULTY_KEY, post(AVAILABILITY), input, 201);
            String path = AVAILABILITY + "/" + created.required("id").asLong();
            assertThat(created.required("start").asText()).isEqualTo("2026-10-08T15:00:00Z");

            ObjectNode laterEnd = input.put("end", "2026-10-08T20:00");
            assertIntervalIsInaccessible(CLUB_KEY, path, laterEnd);
            assertThat(send(FACULTY_KEY, get(path), 200)).isEqualTo(created);

            JsonNode updated = send(FACULTY_KEY, put(path), laterEnd, 200);
            assertThat(updated.required("end").asText()).isEqualTo("2026-10-08T17:00:00Z");
            send(FACULTY_KEY, post(RESET), 409);
            assertThat(send(FACULTY_KEY, get(path), 200)).isEqualTo(updated);
        }

        private void assertIntervalIsInaccessible(String contextKey, String path, ObjectNode edit) throws Exception {
            send(contextKey, get(path), 404);
            send(contextKey, put(path), edit, 404);
            send(contextKey, delete(path), 404);
        }

        @Test
        @Transactional
        void sameTenantStillRequiresThePlannedUsersOwnership() throws Exception {
            // Abu naudotojai priklauso tai pačiai erdvei, todėl šis atvejis patikrina būtent naudotojo ID.
            DemoContext colleague = new DemoContext("test-only", "Testo naudotojas", 1, 12);
            repository.createContext(colleague);
            Task input = new Task(1, "Kito naudotojo darbas", Instant.parse("2026-10-08T18:30:00Z"), Priority.LOW, 60, false);
            Task created = service.saveTask(colleague, input, true);
            String path = TASKS + "/" + created.id();

            send(FACULTY_KEY, get(path), 404);
            send(FACULTY_KEY, put(path), taskInput(), 404);
            send(FACULTY_KEY, delete(path), 404);

            assertThat(service.task(colleague, created.id())).isEqualTo(created);
            assertThat(send(FACULTY_KEY, get(TASKS), 200).findValuesAsText("id")).containsExactly("101", "102");
        }

        @Test
        void compositeForeignKeyRejectsSessionReferencingOtherTenant() {
            // 201 yra klubo užduotis. Sudėtinis išorinis raktas tikrina ir užduotį, ir jos savininką.
            Session clubSession = new Session(201,
                    Instant.parse("2026-10-07T15:00:00Z"), Instant.parse("2026-10-07T16:00:00Z"));

            assertThatThrownBy(() -> repository.insertSession(FACULTY, clubSession))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(service.schedule(FACULTY).sessions()).hasSize(4);
        }
    }

    /** Netinkama užklausa turi grąžinti klaidą dar prieš keičiant duomenis. */
    @Nested
    class RequestValidation {
        @Test
        void ownershipFieldsAndUnknownContextsAreRejected() throws Exception {
            send(FACULTY_KEY, post(TASKS), taskInput().put("tenantId", 2).put("userId", 22), 400);
            send(FACULTY_KEY, post(PLAN), planInput().put("taskId", 201), 400);
            send(FACULTY_KEY, get("/api/tasks/201/sessions"), 404);

            mvc.perform(authenticated(get(TASKS), FACULTY_KEY).header(CONTEXT_HEADER, "nezinomas"))
                    .andExpect(status().isForbidden());
            mvc.perform(authenticated(get(TASKS), FACULTY_KEY))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString(CONTEXT_HEADER)));

            assertThat(service.tasks(FACULTY)).hasSize(2);
            assertThat(service.tasks(CLUB)).hasSize(1);
        }

        @Test
        void rejectsUnknownPriority() throws Exception {
            send(FACULTY_KEY, post(TASKS), taskInput().put("priority", "URGENT"), 400);
        }

        @Test
        void rejectsFractionalMinutesAndDays() throws Exception {
            send(FACULTY_KEY, post(TASKS), taskInput().put("remainingMinutes", 15.9), 400);
            send(FACULTY_KEY, post(PLAN), planInput().put("horizonDays", 1.9), 400);
        }

        @Test
        void rejectsIntervalEndingBeforeItStarts() throws Exception {
            send(FACULTY_KEY, post(AVAILABILITY), intervalInput("2026-10-05T19:00", "2026-10-05T18:00"), 400);
        }

        @ParameterizedTest
        @MethodSource("invalidTaskBodies")
        void malformedJsonAndScalarTypesAreRejectedWithoutSaving(String body) throws Exception {
            SavedSchedule saved = service.schedule(FACULTY);
            Task original = service.task(FACULTY, 101);

            JsonNode error = send(FACULTY_KEY, put(FACULTY_TASK).content(body), 400);

            assertThat(error.required("message").asText()).isNotBlank();
            assertThat(service.task(FACULTY, 101)).isEqualTo(original);
            assertThat(service.schedule(FACULTY)).isEqualTo(saved);
        }

        private static List<String> invalidTaskBodies() {
            // Pasikartojantį lauką ir tekstą už objekto ribų tenka siųsti kaip neapdorotą JSON tekstą.
            return List.of(
                    taskInput().put("title", 123).toString(),
                    taskInput().put("title", true).toString(),
                    taskInput().put("title", 12.5).toString(),
                    taskInput().put("done", 1).toString(),
                    taskInput().put("done", "false").toString(),
                    taskInput().put("remainingMinutes", "60").toString(),
                    taskInput() + " garbage",
                    taskInput() + " {}",
                    """
                    {"title":"Dubliuota","title":"Pakeista","deadline":"2026-10-07T21:30+03:00",
                     "priority":"HIGH","remainingMinutes":60,"done":false}
                    """);
        }

        @ParameterizedTest
        @MethodSource("invalidPlanBodies")
        void malformedPlanLeavesSavedScheduleIntact(String body) throws Exception {
            SavedSchedule saved = service.schedule(FACULTY);
            send(FACULTY_KEY, post(PLAN).content(body), 400);
            assertThat(service.schedule(FACULTY)).isEqualTo(saved);
        }

        private static List<String> invalidPlanBodies() {
            return List.of(
                    planInput().put("horizonDays", "3").toString(),
                    planInput() + " garbage",
                    """
                    {"planningStart":"2026-10-05T18:00+03:00","horizonDays":1,"horizonDays":3}
                    """);
        }

        @Test
        void unsupportedHttpFormatsReturnClientErrorsBeforeChangingData() throws Exception {
            SavedSchedule saved = service.schedule(FACULTY);
            mvc.perform(authenticated(post(PLAN), FACULTY_KEY).header(CONTEXT_HEADER, FACULTY_KEY)
                            .contentType(MediaType.TEXT_PLAIN).content(planInput().toString()))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(jsonPath("$.message").value("Content-Type: siųskite duomenis application/json formatu."));

            ObjectNode laterPlan = planInput().put("planningStart", "2026-10-05T19:00+03:00");
            mvc.perform(authenticated(post(PLAN), FACULTY_KEY).header(CONTEXT_HEADER, FACULTY_KEY).contentType(MediaType.APPLICATION_JSON)
                            .accept(MediaType.APPLICATION_XML).content(laterPlan.toString()))
                    .andExpect(status().isNotAcceptable())
                    .andExpect(jsonPath("$.message").value("Accept: API atsakymas pateikiamas application/json formatu."));
            assertThat(service.schedule(FACULTY)).isEqualTo(saved);
        }

        @Test
        void jsonResponsesDeclareUtf8AndPreserveLithuanianText() throws Exception {
            String title = "Įžanga: užduotis ąčęėįšųūž";
            ObjectNode renamed = taskInput().put("title", title);

            // Skaitome pagal atsakyme nurodytą koduotę, kaip darytų API klientas.
            MockHttpServletResponse saved = exchange(FACULTY_KEY, put(FACULTY_TASK).content(renamed.toString()), 200);
            assertThat(saved.getContentType()).isEqualTo("application/json;charset=UTF-8");
            assertThat(json.readTree(saved.getContentAsString()).required("title").asText()).isEqualTo(title);

            ObjectNode invalid = taskInput().put("remainingMinutes", -15);
            MockHttpServletResponse error = exchange(FACULTY_KEY, put(FACULTY_TASK).content(invalid.toString()), 400);
            assertThat(error.getContentType()).isEqualTo("application/json;charset=UTF-8");
            assertThat(json.readTree(error.getContentAsString()).required("message").asText()).contains("trukmė", "minučių");
            assertThat(service.task(FACULTY, 101).title()).isEqualTo(title);
        }
    }

    /** Lyginame Vilniaus vietinį laiką įvestyje su tiksliu UTC momentu API atsakyme. */
    @Nested
    class VilniusTime {
        @ParameterizedTest
        @ValueSource(strings = {
                "2026-10-25T03:30", "2026-03-29T03:30",
                "2026-03-29T03:30+03:00", "2026-10-25T03:30+04:00"
        })
        void rejectsAmbiguousOrNonexistentLocalTimeAndInvalidOffsets(String deadline) throws Exception {
            send(FACULTY_KEY, post(TASKS), taskInput().put("deadline", deadline), 400);
        }

        @Test
        void autumnOffsetsDistinguishTheTwoOccurrencesOfTheSameLocalTime() throws Exception {
            // Tą pačią vietinę valandą laikrodis rodo du kartus. Poslinkis nurodo, kuris momentas pasirinktas.
            JsonNode first = send(FACULTY_KEY, post(TASKS), taskInput().put("deadline", "2026-10-25T03:30+03:00"), 201);
            JsonNode second = send(FACULTY_KEY, post(TASKS), taskInput().put("deadline", "2026-10-25T03:30+02:00"), 201);

            assertThat(first.required("deadline").asText()).isEqualTo("2026-10-25T00:30:00Z");
            assertThat(second.required("deadline").asText()).isEqualTo("2026-10-25T01:30:00Z");
        }

        @Test
        void subMicrosecondTimesAreRejectedBeforeSaving() throws Exception {
            SavedSchedule saved = service.schedule(FACULTY);
            Task original = service.task(FACULTY, 101);
            List<Availability> intervals = service.availability(FACULTY);
            String tooPrecise = "2026-10-05T18:00:00.0000001+03:00";

            JsonNode error = send(FACULTY_KEY, put(FACULTY_TASK), taskInput().put("deadline", tooPrecise), 400);
            assertThat(error.required("message").asText()).contains("mikrosekundės");
            send(FACULTY_KEY, put(FACULTY_INTERVAL), intervalInput(tooPrecise, "2026-10-05T19:00"), 400);
            send(FACULTY_KEY, post(PLAN), planInput().put("planningStart", tooPrecise), 400);

            assertThat(service.task(FACULTY, 101)).isEqualTo(original);
            assertThat(service.availability(FACULTY)).isEqualTo(intervals);
            assertThat(service.schedule(FACULTY)).isEqualTo(saved);
        }

        @Test
        void microsecondsArePreservedAndWorkStartsOnTheNextQuarterHour() throws Exception {
            String start = "2026-10-05T18:00:00.123456";
            JsonNode task = send(FACULTY_KEY, put(FACULTY_TASK),
                    taskInput().put("deadline", "2026-10-07T21:30:00.123456+03:00"), 200);
            assertThat(task.required("deadline").asText()).isEqualTo("2026-10-07T18:30:00.123456Z");
            JsonNode interval = send(FACULTY_KEY, put(FACULTY_INTERVAL), intervalInput(start, "2026-10-05T21:30"), 200);
            assertThat(interval.required("start").asText()).isEqualTo("2026-10-05T15:00:00.123456Z");

            JsonNode result = send(FACULTY_KEY, post(PLAN), planInput().put("planningStart", start + "+03:00"), 200);

            assertThat(result.required("planningStart").asText()).isEqualTo("2026-10-05T15:00:00.123456Z");
            assertThat(result.requiredAt("/sessions/0/start").asText()).isEqualTo("2026-10-05T15:15:00Z");
        }
    }

    // Kiekvienas iškvietimas sukuria naują objektą, todėl testas gali pakeisti vieną lauką savo scenarijui.
    private static ObjectNode taskInput() {
        return JsonNodeFactory.instance.objectNode()
                .put("title", "Pakeista")
                .put("deadline", "2026-10-07T21:30+03:00")
                .put("priority", "HIGH")
                .put("remainingMinutes", 60)
                .put("done", false);
    }

    private static ObjectNode planInput() {
        return JsonNodeFactory.instance.objectNode()
                .put("planningStart", "2026-10-05T18:00+03:00")
                .put("horizonDays", 3);
    }

    private static ObjectNode intervalInput(String start, String end) {
        return JsonNodeFactory.instance.objectNode().put("start", start).put("end", end);
    }

    private JsonNode send(String contextKey, MockHttpServletRequestBuilder request, ObjectNode body,
                          int expectedStatus) throws Exception {
        return send(contextKey, request.content(body.toString()), expectedStatus);
    }

    private JsonNode send(String contextKey, MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MockHttpServletResponse response = exchange(contextKey, request, expectedStatus);
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        return body.isEmpty() ? json.nullNode() : json.readTree(body);
    }

    private final java.util.Map<String, String> tokens = new java.util.HashMap<>();

    private MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder request, String name) throws Exception {
        if (!tokens.containsKey(name)) {
            var credentials = json.createObjectNode().put("username", name).put("password", "bandymas-test");
            var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(credentials.toString())).andExpect(status().isOk()).andReturn().getResponse();
            tokens.put(name, json.readTree(login.getContentAsByteArray()).required("token").asText());
        }
        return request.header("Authorization", "Bearer " + tokens.get(name));
    }

    private MockHttpServletResponse exchange(String contextKey, MockHttpServletRequestBuilder request,
                                             int expectedStatus) throws Exception {
        return mvc.perform(authenticated(request, contextKey).header(CONTEXT_HEADER, contextKey).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse();
    }
}
