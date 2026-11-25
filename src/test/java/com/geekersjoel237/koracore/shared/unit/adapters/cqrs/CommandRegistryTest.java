package com.geekersjoel237.koracore.shared.unit.adapters.cqrs;

import com.geekersjoel237.koracore.shared.adapters.in.cqrs.CommandRegistry;
import com.geekersjoel237.koracore.shared.adapters.in.cqrs.CommandRegistryVerifier;
import com.geekersjoel237.koracore.shared.adapters.in.cqrs.RegisteredCommandBus;
import com.geekersjoel237.koracore.shared.application.cqrs.Command;
import com.geekersjoel237.koracore.shared.application.cqrs.UnregisteredCommandException;
import com.geekersjoel237.koracore.shared.domain.vo.Id;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class CommandRegistryTest {

    private static <R> R dispatch(CommandRegistry registry, Command<R> command) {
        return new RegisteredCommandBus(registry, List.of()).dispatch(command);
    }

    @Test
    void should_dispatch_to_the_use_case_registered_for_the_command() {
        // given
        var registry = new CommandRegistry()
                .register(SampleCommands.Unregistered.class, command -> "handled " + command.correlationId().value());

        // when
        String answer = dispatch(registry, new SampleCommands.Unregistered(new Id("corr-1")));

        // then
        assertThat(answer).isEqualTo("handled corr-1");
    }

    @Test
    void should_refuse_a_command_it_does_not_know() {
        // given
        var registry = new CommandRegistry();

        // when
        Throwable thrown = catchThrowable(() -> dispatch(registry, new SampleCommands.Unregistered(new Id("corr-1"))));

        // then
        assertThat(thrown)
                .isInstanceOf(UnregisteredCommandException.class)
                .hasMessageContaining("Unregistered");
    }

    @Test
    void should_refuse_to_register_the_same_command_twice() {
        // given
        var registry = new CommandRegistry().register(SampleCommands.Unregistered.class, command -> "first");

        // when
        Throwable thrown = catchThrowable(() -> registry.register(SampleCommands.Unregistered.class, command -> "second"));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("registered twice");
    }

    @Test
    void should_fail_startup_when_a_declared_command_has_no_use_case() {
        // given
        Set<Class<?>> declared = Set.of(SampleCommands.Sample.class, SampleCommands.Another.class,
                SampleCommands.Unregistered.class);
        Set<Class<?>> registered = Set.of(SampleCommands.Sample.class, SampleCommands.Another.class);

        // when
        Throwable thrown = catchThrowable(() -> CommandRegistryVerifier.verify(declared, registered));

        // then
        assertThat(thrown)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unregistered")
                .hasMessageContaining("BusConfiguration");
    }

    @Test
    void should_fail_startup_when_the_scan_finds_no_command_at_all() {
        // given
        Set<Class<?>> nothing = Set.of();

        // when
        Throwable thrown = catchThrowable(() -> CommandRegistryVerifier.verify(nothing, nothing));

        // then
        assertThat(thrown)
                .describedAs("a scan finding nothing would let every command through unchecked")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("scan is misconfigured");
    }

    @Test
    void should_pass_startup_when_every_declared_command_is_registered() {
        // given
        Set<Class<?>> both = Set.of(SampleCommands.Sample.class, SampleCommands.Another.class);

        // when
        Throwable thrown = catchThrowable(() -> CommandRegistryVerifier.verify(both, both));

        // then
        assertThat(thrown).isNull();
    }
}
