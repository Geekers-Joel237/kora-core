package com.geekersjoel237.koracore.shared.integration.persistence;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class VersionedEntityContractTest extends AbstractRepositoryTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void should_give_no_version_column_to_immutable_entities() {
        // given
        List<String> immutable = List.of("ledger_entries", "trx_state_historics", "ledgers");

        // when
        Map<String, Throwable> versionReads = readVersionOf(immutable);

        // then
        assertThat(versionReads).allSatisfy((table, thrown) -> assertThat(thrown)
                .as("Table '%s' must NOT have a version column", table)
                .isInstanceOf(BadSqlGrammarException.class));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void should_give_a_version_column_to_mutable_entities() {
        // given
        List<String> mutable = List.of("accounts", "transactions", "users", "customers");

        // when
        Map<String, Throwable> versionReads = readVersionOf(mutable);

        // then
        assertThat(versionReads).allSatisfy((table, thrown) -> assertThat(thrown)
                .as("Table '%s' must have a version column", table)
                .isNull());
    }

    private Map<String, Throwable> readVersionOf(List<String> tables) {
        Map<String, Throwable> outcomes = new LinkedHashMap<>();
        for (String table : tables)
            outcomes.put(table, catchThrowable(() -> jdbcTemplate.execute("SELECT version FROM " + table + " LIMIT 1")));
        return outcomes;
    }
}