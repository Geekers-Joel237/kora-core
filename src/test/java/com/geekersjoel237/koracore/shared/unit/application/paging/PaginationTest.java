package com.geekersjoel237.koracore.shared.unit.application.paging;

import com.geekersjoel237.koracore.shared.application.cqrs.paging.Pagination;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class PaginationTest {

    @Test
    void should_default_the_limit_when_none_is_given() {
        // given
        Integer noLimit = null;

        // when
        Pagination fromNull = Pagination.of(noLimit);
        Pagination firstPage = Pagination.firstPage();

        // then
        assertThat(fromNull.limit()).isEqualTo(Pagination.DEFAULT_LIMIT);
        assertThat(firstPage.limit()).isEqualTo(Pagination.DEFAULT_LIMIT);
    }

    @Test
    void should_keep_the_limit_it_was_given() {
        // given
        int limit = 5;

        // when
        Pagination pagination = Pagination.of(limit);

        // then
        assertThat(pagination.limit()).isEqualTo(limit);
    }

    @Test
    void should_accept_the_ceiling_itself() {
        // given
        int ceiling = Pagination.MAX_LIMIT;

        // when
        Pagination pagination = Pagination.of(ceiling);

        // then
        assertThat(pagination.limit()).isEqualTo(ceiling);
    }

    @Test
    void should_refuse_a_limit_over_the_ceiling() {
        // given
        int overTheCeiling = Pagination.MAX_LIMIT + 1;

        // when
        Throwable thrown = catchThrowable(() -> Pagination.of(overTheCeiling));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_refuse_an_empty_or_negative_limit() {
        // given
        int empty = 0;
        int negative = -1;

        // when
        Throwable fromEmpty = catchThrowable(() -> Pagination.of(empty));
        Throwable fromNegative = catchThrowable(() -> Pagination.of(negative));

        // then
        assertThat(fromEmpty).isInstanceOf(IllegalArgumentException.class);
        assertThat(fromNegative).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_fetch_one_row_past_the_limit() {
        // given
        Pagination pagination = Pagination.of(20);

        // when
        int fetchSize = pagination.fetchSize();

        // then
        assertThat(fetchSize)
                .describedAs("one row past the limit tells whether a next page exists, without counting the set")
                .isEqualTo(21);
    }
}
