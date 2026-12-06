package lt.dotask.persistence;

import lt.dotask.application.DemoContext;
import lt.dotask.domain.PlanningSettings;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class WorkspaceRepository {
    private final JdbcTemplate jdbc;
    public WorkspaceRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Space(long tenantId, String key, String name, String role) {
        public DemoContext context(long userId) { return new DemoContext(key, name, tenantId, userId); }
    }

    private static final String SPACES = """
            SELECT w.id,w.workspace_key,w.name,m.role FROM workspace w
            JOIN workspace_member m ON m.tenant_id=w.id WHERE m.user_id=?
            """;

    public List<Space> spaces(long userId) { return selectSpaces(SPACES + " ORDER BY w.id", userId); }

    public Optional<Space> membership(long userId, String key) {
        return selectSpaces(SPACES + " AND w.workspace_key=?", userId, key).stream().findFirst();
    }

    private List<Space> selectSpaces(String sql, Object... args) {
        return jdbc.query(sql, (row, i) -> new Space(row.getLong(1), row.getString(2),
                row.getString(3), row.getString(4)), args);
    }

    public boolean seedWorkspace(DemoContext context) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM workspace WHERE id=?", Integer.class, context.tenantId()) > 0) return false;
        insertWorkspace(context);
        return true;
    }

    public String lockAccount(long userId) {
        return jdbc.queryForObject("SELECT username FROM app_account WHERE id=? FOR UPDATE", String.class, userId);
    }

    public DemoContext createPersonal(long userId, String username, String key) {
        long id = jdbc.queryForObject("SELECT nextval('personal_workspace_id')", Long.class);
        var context = new DemoContext(key, username + " · asmeninė erdvė", id, userId);
        insertWorkspace(context);
        return context;
    }

    private void insertWorkspace(DemoContext context) {
        var defaults = PlanningSettings.defaults();
        jdbc.update("INSERT INTO workspace(id,workspace_key,name,session_max,break_minutes,daily_limit) VALUES (?,?,?,?,?,?)",
                context.tenantId(), context.key(), context.name(), defaults.sessionMaxMinutes(), defaults.breakMinutes(), defaults.dailyLimitMinutes());
    }

    public void lock(long tenantId) {
        jdbc.queryForObject("SELECT id FROM workspace WHERE id=? FOR UPDATE", Long.class, tenantId);
    }

    public PlanningSettings settings(long tenantId) {
        return jdbc.queryForObject("SELECT session_max,break_minutes,daily_limit FROM workspace WHERE id=?",
                (row, i) -> new PlanningSettings(row.getInt(1), row.getInt(2), row.getInt(3)), tenantId);
    }

    public void updateSettings(long tenantId, PlanningSettings settings) {
        jdbc.update("UPDATE workspace SET session_max=?,break_minutes=?,daily_limit=? WHERE id=?",
                settings.sessionMaxMinutes(), settings.breakMinutes(), settings.dailyLimitMinutes(), tenantId);
        jdbc.update("UPDATE demo_context SET stale=TRUE WHERE tenant_id=?", tenantId);
    }

    public record Member(long userId, String username, String role) { }
    public List<Member> members(long tenantId) {
        return jdbc.query("""
                SELECT a.id,a.username,m.role FROM workspace_member m JOIN app_account a ON a.id=m.user_id
                WHERE m.tenant_id=? ORDER BY a.username
                """, (row, i) -> new Member(row.getLong(1), row.getString(2), row.getString(3)), tenantId);
    }

    public Optional<Long> accountId(String username) {
        return jdbc.queryForList("SELECT id FROM app_account WHERE username=?", Long.class, username).stream().findFirst();
    }

    public void add(DemoContext context, String role) {
        jdbc.update("INSERT INTO workspace_member(tenant_id,user_id,role) VALUES (?,?,?)", context.tenantId(), context.userId(), role);
    }

    public int removeMember(long tenantId, long userId) {
        return jdbc.update("DELETE FROM workspace_member WHERE tenant_id=? AND user_id=? AND role='MEMBER'", tenantId, userId);
    }
}
