package com.geekersjoel237.koracore.shared.unit.adapters.cqrs;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.geekersjoel237.koracore.shared.adapters.in.cqrs.AntiReplayMiddleware;
import com.geekersjoel237.koracore.shared.adapters.in.cqrs.CommandRegistry;
import com.geekersjoel237.koracore.shared.adapters.in.cqrs.CorrelationIdMiddleware;
import com.geekersjoel237.koracore.shared.adapters.in.cqrs.RegisteredCommandBus;
import com.geekersjoel237.koracore.shared.adapters.in.cqrs.ValidationMiddleware;
import com.geekersjoel237.koracore.shared.application.cqrs.Command;
import com.geekersjoel237.koracore.shared.application.cqrs.CommandReplayedException;
import com.geekersjoel237.koracore.shared.application.cqrs.Middleware;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import com.geekersjoel237.koracore.shared.ports.in.CommandBus;
import com.geekersjoel237.koracore.shared.unit.doubles.MutableClock;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class CommandBusChainTest {

    private static final Id CORRELATION = new Id("corr-abc");

    private static final Validator VALIDATOR =
            Validation.buildDefaultValidatorFactory().getValidator();

    private static final String ANSWER = "handled";

    private static final Clock TEN_O_CLOCK = Clock.fixed(Instant.parse("2026-09-05T10:00:00Z"), ZoneOffset.UTC);

    private static CommandRegistry registryAnswering() {
        return new CommandRegistry().register(SampleCommands.Sample.class, command -> ANSWER);
    }

    @Test
    void should_wrap_the_use_case_with_the_first_middleware_outermost() {
        // given
        List<String> trace = new ArrayList<>();
        CommandRegistry registry = new CommandRegistry()
                .register(SampleCommands.Sample.class, command -> {
                    trace.add("use case");
                    return ANSWER;
                });
        CommandBus bus = new RegisteredCommandBus(registry,
                List.of(recording(trace, "outer"), recording(trace, "inner")));

        // when
        String answer = bus.dispatch(SampleCommands.sample(CORRELATION));

        // then
        assertThat(answer).isEqualTo(ANSWER);
        assertThat(trace).containsExactly(
                "outer in", "inner in", "use case", "inner out", "outer out");
    }

    @Test
    void should_never_reach_the_use_case_when_a_middleware_refuses() {
        // given
        List<String> trace = new ArrayList<>();
        CommandRegistry registry = new CommandRegistry()
                .register(SampleCommands.Sample.class, command -> {
                    trace.add("use case");
                    return ANSWER;
                });
        Middleware refusing = new Middleware() {
            @Override
            public <R> R around(Command<R> command, Supplier<R> next) {
                throw new IllegalStateException("refused");
            }
        };
        CommandBus bus = new RegisteredCommandBus(registry, List.of(refusing));

        // when
        Throwable thrown = catchThrowable(() -> bus.dispatch(SampleCommands.sample(CORRELATION)));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
        assertThat(trace).isEmpty();
    }

    @Test
    void should_publish_the_correlation_id_for_the_duration_of_the_dispatch_and_no_longer() {
        // given
        List<String> seenInside = new ArrayList<>();
        CommandRegistry registry = new CommandRegistry()
                .register(SampleCommands.Sample.class, command -> {
                    seenInside.add(MDC.get(CorrelationIdMiddleware.MDC_KEY));
                    return ANSWER;
                });
        CommandBus bus = new RegisteredCommandBus(registry, List.of(new CorrelationIdMiddleware()));

        // when
        bus.dispatch(SampleCommands.sample(CORRELATION));

        // then
        assertThat(seenInside).containsExactly("corr-abc");
        assertThat(MDC.get(CorrelationIdMiddleware.MDC_KEY))
                .describedAs("a leaked MDC entry would tag the next request with this one's id")
                .isNull();
    }

    @Test
    void should_leave_the_correlation_id_an_http_request_already_published() {
        // given
        List<String> seenInside = new ArrayList<>();
        CommandRegistry registry = new CommandRegistry()
                .register(SampleCommands.Sample.class, command -> {
                    seenInside.add(MDC.get(CorrelationIdMiddleware.MDC_KEY));
                    return ANSWER;
                });
        CommandBus bus = new RegisteredCommandBus(registry, List.of(new CorrelationIdMiddleware()));
        MDC.put(CorrelationIdMiddleware.MDC_KEY, "from-the-request");
        try {
            // when
            bus.dispatch(SampleCommands.sample(CORRELATION));

            // then
            assertThat(seenInside).containsExactly("from-the-request");
            assertThat(MDC.get(CorrelationIdMiddleware.MDC_KEY)).isEqualTo("from-the-request");
        } finally {
            MDC.remove(CorrelationIdMiddleware.MDC_KEY);
        }
    }

    @Test
    void should_log_the_command_type_and_never_its_contents() {
        // given
        var logger = (ch.qos.logback.classic.Logger)
                LoggerFactory.getLogger(CorrelationIdMiddleware.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
        appender.start();
        logger.addAppender(appender);
        Level original = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        CommandBus bus = new RegisteredCommandBus(registryAnswering(), List.of(new CorrelationIdMiddleware()));
        try {
            // when
            bus.dispatch(SampleCommands.sample(CORRELATION));

            // then
            List<String> lines = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(lines)
                    .describedAs("the guard is worthless if nothing was logged at all")
                    .isNotEmpty()
                    .allSatisfy(line -> assertThat(line).contains("Sample"));
            assertThat(String.join("\n", lines))
                    .describedAs("no PIN, no amount, no customer in a log line")
                    .doesNotContain(SampleCommands.SECRET)
                    .doesNotContain("customer-1");
        } finally {
            logger.setLevel(original);
            logger.detachAppender(appender);
        }
    }

    @Test
    void should_refuse_a_command_without_a_correlation_id() {
        // given
        CommandBus bus = new RegisteredCommandBus(registryAnswering(),
                List.of(new ValidationMiddleware(VALIDATOR)));

        // when
        Throwable thrown = catchThrowable(() -> bus.dispatch(SampleCommands.sample(null)));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Sample")
                .hasMessageContaining("correlation id");
    }

    @Test
    void should_refuse_a_correlation_id_already_seen_inside_the_window() {
        // given
        CommandBus bus = new RegisteredCommandBus(registryAnswering(),
                List.of(new AntiReplayMiddleware(Duration.ofMinutes(5), TEN_O_CLOCK)));
        String first = bus.dispatch(SampleCommands.sample(CORRELATION));

        // when
        Throwable thrown = catchThrowable(() -> bus.dispatch(SampleCommands.sample(CORRELATION)));

        // then
        assertThat(first).isEqualTo(ANSWER);
        assertThat(thrown)
                .isInstanceOf(CommandReplayedException.class)
                .hasMessageContaining("corr-abc");
    }

    @Test
    void should_accept_a_different_correlation_id_carrying_the_very_same_payload() {
        // given
        CommandBus bus = new RegisteredCommandBus(registryAnswering(),
                List.of(new AntiReplayMiddleware(Duration.ofMinutes(5), TEN_O_CLOCK)));
        bus.dispatch(SampleCommands.sample(new Id("corr-1")));

        // when
        String answer = bus.dispatch(SampleCommands.sample(new Id("corr-2")));

        // then
        assertThat(answer)
                .describedAs("a customer topping up twice for the same amount is not a replay")
                .isEqualTo(ANSWER);
    }

    @Test
    void should_forget_a_correlation_id_once_the_window_has_passed() {
        // given
        var clock = MutableClock.at(Instant.parse("2026-09-05T10:00:00Z"));
        CommandBus bus = new RegisteredCommandBus(registryAnswering(),
                List.of(new AntiReplayMiddleware(Duration.ofMinutes(5), clock)));
        bus.dispatch(SampleCommands.sample(CORRELATION));
        clock.advance(Duration.ofMinutes(6));

        // when
        String answer = bus.dispatch(SampleCommands.sample(CORRELATION));

        // then
        assertThat(answer)
                .describedAs("the window is a window, not a permanent ban on an id")
                .isEqualTo(ANSWER);
    }

    private static Middleware recording(List<String> trace, String name) {
        return new Middleware() {
            @Override
            public <R> R around(Command<R> command, Supplier<R> next) {
                trace.add(name + " in");
                R result = next.get();
                trace.add(name + " out");
                return result;
            }
        };
    }
}
