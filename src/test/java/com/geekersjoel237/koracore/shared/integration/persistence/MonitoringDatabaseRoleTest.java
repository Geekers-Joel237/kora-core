package com.geekersjoel237.koracore.shared.integration.persistence;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class MonitoringDatabaseRoleTest extends AbstractRepositoryTest {

    private static final Path AGENT_QUERIES = Path.of("monitoring/alloy/postgres-queries.yaml");

    private final JdbcTemplate monitor = asMonitor();

    @Test
    void should_make_the_monitoring_role_a_member_of_pg_monitor() {
        // given
        String query = "SELECT pg_has_role(current_user, 'pg_monitor', 'MEMBER')";

        // when
        Boolean member = monitor.queryForObject(query, Boolean.class);

        // then
        assertThat(member).describedAs("the agent reads every statistics view through pg_monitor").isTrue();
    }

    @Test
    void should_not_make_the_monitoring_role_a_superuser() {
        // given
        String query = "SELECT rolsuper OR rolcreaterole OR rolcreatedb FROM pg_roles WHERE rolname = current_user";

        // when
        Boolean privileged = monitor.queryForObject(query, Boolean.class);

        // then
        assertThat(privileged).isFalse();
    }

    @Test
    void should_run_the_agent_s_archiver_query_as_the_monitoring_role() throws IOException {
        // given
        String query = archiverQuery();

        // when
        Map<String, Object> row = monitor.queryForMap(query);

        // then
        assertThat(row).describedAs("the query of %s", AGENT_QUERIES)
                .containsOnlyKeys("archived_count", "failed_count", "failing", "pending_segments");
    }

    @Test
    void should_not_let_the_monitoring_role_read_a_row() {
        // given
        String accounts = "SELECT COUNT(*) FROM accounts";
        String ledger = "SELECT COUNT(*) FROM ledger_entries";

        // when
        Throwable readingAccounts = catchThrowable(() -> monitor.queryForObject(accounts, Long.class));
        Throwable readingLedger = catchThrowable(() -> monitor.queryForObject(ledger, Long.class));

        // then
        assertThat(readingAccounts).hasStackTraceContaining("permission denied");
        assertThat(readingLedger).hasStackTraceContaining("permission denied");
    }

    private static String archiverQuery() throws IOException {
        String queries = Files.readString(AGENT_QUERIES);
        int start = queries.indexOf("query: |") + "query: |".length();
        int end = queries.indexOf("metrics:", start);
        return queries.substring(start, end).strip();
    }
}
