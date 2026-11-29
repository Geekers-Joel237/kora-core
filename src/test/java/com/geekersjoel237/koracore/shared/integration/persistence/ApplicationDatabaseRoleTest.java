package com.geekersjoel237.koracore.shared.integration.persistence;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class ApplicationDatabaseRoleTest extends AbstractRepositoryTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void should_not_connect_the_application_as_a_superuser() {
        // given
        String query = "SELECT rolsuper FROM pg_roles WHERE rolname = current_user";

        // when
        Boolean superuser = jdbc.queryForObject(query, Boolean.class);

        // then
        assertThat(superuser).describedAs("connected as %s",
                jdbc.queryForObject("SELECT current_user", String.class)).isFalse();
    }

    @Test
    void should_not_let_the_application_create_a_table() {
        // given
        String sql = "CREATE TABLE l11_probe (id INT)";

        // when
        Throwable thrown = catchThrowable(() -> jdbc.execute(sql));

        // then
        assertThat(thrown).hasStackTraceContaining("permission denied");
    }

    @Test
    void should_not_let_the_application_drop_a_table() {
        // given
        String sql = "DROP TABLE refresh_tokens";

        // when
        Throwable thrown = catchThrowable(() -> jdbc.execute(sql));

        // then
        assertThat(thrown).hasStackTraceContaining("must be owner");
    }

    @Test
    void should_not_let_the_application_alter_a_table() {
        // given
        String sql = "ALTER TABLE accounts ADD COLUMN l11_probe INT";

        // when
        Throwable thrown = catchThrowable(() -> jdbc.execute(sql));

        // then
        assertThat(thrown).hasStackTraceContaining("must be owner");
    }

    @Test
    void should_not_let_the_application_truncate_a_table() {
        // given
        String sql = "TRUNCATE ledger_entries";

        // when
        Throwable thrown = catchThrowable(() -> jdbc.execute(sql));

        // then
        assertThat(thrown).hasStackTraceContaining("permission denied");
    }

    @Test
    void should_not_let_the_application_disable_the_append_only_trigger() {
        // given
        String sql = "ALTER TABLE ledger_entries DISABLE TRIGGER ledger_entries_append_only";

        // when
        Throwable thrown = catchThrowable(() -> jdbc.execute(sql));

        // then
        assertThat(thrown).hasStackTraceContaining("must be owner");
    }

    @Test
    void should_give_the_application_no_right_to_update_or_delete_ledger_rows() {
        // given
        String update = "UPDATE ledger_entries SET amount = amount WHERE false";
        String delete = "DELETE FROM trx_state_historics WHERE false";

        // when
        Throwable updating = catchThrowable(() -> jdbc.update(update));
        Throwable deleting = catchThrowable(() -> jdbc.update(delete));

        // then
        assertThat(updating).hasStackTraceContaining("permission denied");
        assertThat(deleting).hasStackTraceContaining("permission denied");
    }

    @Test
    void should_still_let_the_application_read_and_write_its_data() {
        // given
        String read = "SELECT COUNT(*) FROM accounts";
        String write = "UPDATE accounts SET balance_amount = balance_amount WHERE false";

        // when
        Throwable thrown = catchThrowable(() -> {
            jdbc.queryForObject(read, Long.class);
            jdbc.update(write);
        });

        // then
        assertThat(thrown).isNull();
    }
}
