package lt.dotask.mobile;

import java.util.List;
import java.util.Map;
import retrofit2.Call;
import retrofit2.http.*;

interface DoTaskApi {
    record Credentials(String username, String password) {}
    record Login(String token) {}
    record Space(String key, String name) {}
    record NewSpace(String name) {}
    record PlanVersion(long plan, long members) {}
    record PlanContext(String role, boolean sharedPlan, boolean canSwitchPlan, boolean canEditPlan, PlanVersion version) {}
    record Member(long userId, String username, String role, boolean canEditPlan) {}
    record EditPermission(boolean canEditPlan) {}
    record Task(long id, String title, String deadline, String priority, int remainingMinutes, boolean done) {}
    record EditTask(String title, String deadline, String priority, int remainingMinutes, boolean done) {}
    record Interval(long id, String start, String end) {}
    record Slot(long taskId, String start, String end) {}
    record Balance(long taskId, int minutes, List<String> reasons) {}
    record Schedule(String planningStart, Integer horizonDays, boolean stale, List<Slot> sessions, List<Balance> unscheduled) {}
    record Plan(String planningStart, int horizonDays) {}

    @POST("api/auth/register") Call<Void> register(@Body Credentials input);
    @POST("api/auth/login") Call<Login> login(@Body Credentials input);
    @GET("api/workspaces") Call<List<Space>> spaces();
    @POST("api/workspaces") Call<Space> createSpace(@Body NewSpace input);
    @PUT("api/workspaces/personal") Call<Space> personalSpace();
    @GET("api/context") Call<PlanContext> context();
    @GET("api/plan-version") Call<PlanVersion> version();
    @GET("api/members") Call<List<Member>> members();
    @POST("api/members") Call<Void> addMember(@Body Map<String,String> input);
    @PUT("api/members/{id}/permission") Call<Void> permission(@Path("id") long id, @Body EditPermission input);
    @GET("api/tasks") Call<List<Task>> tasks();
    @POST("api/tasks") Call<Task> create(@Body EditTask task);
    @PUT("api/tasks/{id}") Call<Task> update(@Path("id") long id, @Body EditTask task);
    @DELETE("api/tasks/{id}") Call<Void> deleteTask(@Path("id") long id);
    @GET("api/availability") Call<List<Interval>> availability();
    @POST("api/availability") Call<Interval> createInterval(@Body Map<String,String> interval);
    @PUT("api/availability/{id}") Call<Interval> updateInterval(@Path("id") long id, @Body Map<String,String> interval);
    @DELETE("api/availability/{id}") Call<Void> deleteInterval(@Path("id") long id);
    @GET("api/schedule") Call<Schedule> schedule();
    @POST("api/plan") Call<Schedule> plan(@Body Plan input);
}
