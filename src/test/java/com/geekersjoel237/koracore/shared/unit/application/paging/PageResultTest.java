package com.geekersjoel237.koracore.shared.unit.application.paging;

import com.geekersjoel237.koracore.shared.application.cqrs.paging.PageResult;
import com.geekersjoel237.koracore.shared.application.cqrs.paging.Pagination;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PageResultTest {

    private static final Pagination TWO = Pagination.of(2);

    @Test
    void should_announce_a_next_page_when_more_than_the_limit_was_fetched() {
        // given
        List<String> fetched = List.of("a", "b", "c");

        // when
        PageResult<String> page = PageResult.fromFetched(fetched, TWO);

        // then
        assertThat(page.content()).containsExactly("a", "b");
        assertThat(page.hasNext()).isTrue();
    }

    @Test
    void should_announce_no_next_page_when_the_limit_was_not_exceeded() {
        // given
        List<String> exactlyTheLimit = List.of("a", "b");
        List<String> belowTheLimit = List.of("a");

        // when
        PageResult<String> exact = PageResult.fromFetched(exactlyTheLimit, TWO);
        PageResult<String> short_ = PageResult.fromFetched(belowTheLimit, TWO);

        // then
        assertThat(exact.content()).containsExactly("a", "b");
        assertThat(exact.hasNext()).isFalse();
        assertThat(short_.hasNext()).isFalse();
    }

    @Test
    void should_be_empty_without_a_next_page() {
        // given
        List<String> fetched = List.of();

        // when
        PageResult<String> page = PageResult.fromFetched(fetched, TWO);

        // then
        assertThat(page.content()).isEmpty();
        assertThat(page.hasNext()).isFalse();
    }

    @Test
    void should_keep_the_next_page_flag_through_a_mapping() {
        // given
        PageResult<String> page = PageResult.fromFetched(List.of("a", "bb", "ccc"), TWO);

        // when
        PageResult<Integer> lengths = page.map(String::length);

        // then
        assertThat(lengths.content()).containsExactly(1, 2);
        assertThat(lengths.hasNext()).isTrue();
    }

    @Test
    void should_expose_the_last_item_to_build_the_next_cursor_from() {
        // given
        PageResult<String> full = PageResult.fromFetched(List.of("a", "b", "c"), TWO);
        PageResult<String> empty = PageResult.fromFetched(List.<String>of(), TWO);

        // when
        Optional<String> lastOfFull = full.lastItem();
        Optional<String> lastOfEmpty = empty.lastItem();

        // then
        assertThat(lastOfFull).contains("b");
        assertThat(lastOfEmpty).isEmpty();
    }
}
