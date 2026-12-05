package com.geekersjoel237.koracore.shared.unit.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// Layers are located by path segment, never by a fixed directory, so every module is found by one expression.
class HexagonalArchitectureTest {

    private static final Path ROOT =
            Path.of("src", "main", "java", "com", "geekersjoel237", "koracore");

    /**
     * Every type neither JDK nor ours that application/ and ports/ may name. Empty on purpose;
     * an entry costs a line here and the sentence that justifies it. Compared as an equality,
     * so removing the last use of an entry fails too.
     */
    private static final Set<String> FRAMEWORK_ALLOW_LIST = Set.of();

    private static final String[] FORBIDDEN_IN_THE_HEXAGON = {
            "org.springframework.", "jakarta.persistence.", ".infrastructure.", ".adapters."};


    @Test
    void should_name_no_framework_and_no_outer_layer_from_the_domain() {
        // given
        List<Path> domain = filesUnder("domain").toList();

        // when
        List<String> forbidden = importsContaining(domain.stream(), FORBIDDEN_IN_THE_HEXAGON);
        List<String> drivingAdapters = importsOfADrivingAdapter(domain.stream());

        // then
        assertThat(forbidden).describedAs("forbidden imports in domain").isEmpty();
        assertThat(drivingAdapters).describedAs("domain must not name a driving adapter").isEmpty();
    }

    @Test
    void should_name_no_framework_from_the_application_layer() {
        // given
        List<Path> applicationAndPorts = frameworkFreeLayers().toList();

        // when
        List<String> forbidden = importsContaining(applicationAndPorts.stream(), FORBIDDEN_IN_THE_HEXAGON);
        List<String> drivingAdapters = importsOfADrivingAdapter(applicationAndPorts.stream());

        // then
        assertThat(forbidden).describedAs("forbidden imports in application and ports").isEmpty();
        assertThat(drivingAdapters).describedAs("application and ports must not name a driving adapter").isEmpty();
    }

    @Test
    void should_let_an_interactor_name_only_the_driving_port_it_implements() {
        // given
        List<Path> interactors = interactors().toList();

        // when
        List<String> offenders = interactors.stream()
                .filter(file -> ourImports(file).stream()
                        .filter(line -> line.contains(".ports.in.")).count() > 1)
                .map(this::relative)
                .toList();

        // then
        assertThat(offenders)
                .describedAs("a use case is not a dependency of another use case")
                .isEmpty();
    }

    @Test
    void should_declare_one_method_per_driving_port() {
        // given
        List<Path> ports = drivingPorts().toList();

        // when
        List<String> oversized = ports.stream()
                .filter(file -> declaredMethodCount(read(file)) > 1)
                .map(file -> relative(file) + " declares " + declaredMethodCount(read(file)) + " methods")
                .toList();

        // then
        assertThat(oversized).describedAs("one driving port, one use case").isEmpty();
    }

    @Test
    void should_give_every_command_a_port_that_handles_it() {
        // given
        List<Path> commands = filesUnder("application", "command").toList();

        // when
        List<String> unhandled = commands.stream()
                .map(HexagonalArchitectureTest::declaredCommandName)
                .filter(java.util.Objects::nonNull)
                .filter(command -> drivingPorts()
                        .noneMatch(port -> read(port).contains("CommandHandler<" + command + ",")))
                .toList();

        // then
        assertThat(unhandled)
                .describedAs("a command with no CommandHandler port can only be bound by a lambda")
                .isEmpty();
    }

    /** The simple name of a type declaring {@code implements Command<...>}, or null. */
    private static String declaredCommandName(Path file) {
        String source = read(file);
        if (!source.contains("implements Command<")) return null;
        String name = file.getFileName().toString();
        return name.substring(0, name.length() - ".java".length());
    }

    // ResetTestSupportAction is exempt: perf-profile tooling restoring the float after a truncate.
    @Test
    void should_let_no_aggregate_reach_a_driving_adapter() {
        // given
        List<Path> adapters = drivingAdapters().toList();

        // when
        List<String> leaks = adapters.stream()
                .filter(file -> !named(file, "ResetTestSupportAction"))
                .flatMap(file -> ourImports(file).stream()
                        .filter(line -> line.contains(".domain.model."))
                        .map(line -> relative(file) + "  ->  " + line))
                .toList();

        // then
        assertThat(leaks)
                .describedAs("driving adapters map result models, never aggregates")
                .isEmpty();
    }

    @Test
    void should_let_no_interactor_know_the_bus() {
        // given
        List<Path> interactors = interactors().toList();

        // when
        List<String> coupled = interactors.stream()
                .filter(file -> read(file).contains(".application.bus."))
                .map(this::relative)
                .toList();

        // then
        assertThat(coupled)
                .describedAs("the bus dispatches to a use case; the use case does not know it exists")
                .isEmpty();
    }

    @Test
    void should_keep_the_transaction_template_in_its_adapter_and_nowhere_else() {
        // given
        List<Path> sources = javaFilesUnder(ROOT).toList();

        // when
        List<Path> holders = sources.stream()
                .filter(file -> read(file).contains("TransactionTemplate"))
                .toList();

        // then
        assertThat(holders)
                .describedAs("only the driven adapter may name Spring's TransactionTemplate")
                .singleElement()
                .satisfies(file -> assertThat(file.getFileName().toString())
                        .isEqualTo("SpringTransactionBoundary.java"));
    }


    @Test
    void should_let_the_application_layer_name_only_what_the_allow_list_permits() {
        // given
        List<Path> applicationAndPorts = frameworkFreeLayers().toList();

        // when
        Set<String> foreign = applicationAndPorts.stream()
                .flatMap(file -> allImports(file).stream())
                .map(HexagonalArchitectureTest::importedType)
                .filter(type -> !type.startsWith("java.") && !type.startsWith("javax."))
                .filter(type -> !type.startsWith("com.geekersjoel237.koracore."))
                .collect(java.util.stream.Collectors.toCollection(TreeSet::new));

        // then
        assertThat(foreign)
                .describedAs("a foreign type entered the application layer; "
                        + "add it to FRAMEWORK_ALLOW_LIST with the reason, or take it out")
                .isEqualTo(FRAMEWORK_ALLOW_LIST);
    }

    // Composition roots are exempt by construction: they live in config/, not in an intent folder.
    @Test
    void should_let_no_interactor_depend_on_another_interactor() {
        // given
        List<Path> interactors = interactors().toList();

        // when
        List<String> chained = interactors.stream()
                .flatMap(file -> ourImports(file).stream()
                        .filter(line -> line.matches(".*\\.application\\.(command|query)\\.\\w+\\.\\w+Service;"))
                        .map(line -> relative(file) + "  ->  " + line))
                .toList();

        // then
        assertThat(chained)
                .describedAs("a use case is composed by the configuration, never by another use case")
                .isEmpty();
    }

    // A ceiling, not an equality: the perf-profile support endpoints name no driving port.
    @Test
    void should_let_a_driving_adapter_depend_on_at_most_one_driving_port() {
        // given
        List<Path> adapters = drivingAdapters().toList();

        // when
        List<String> wide = adapters.stream()
                .filter(file -> file.getFileName().toString().endsWith("Action.java"))
                .filter(file -> drivingPortImports(file).size() > 1)
                .map(file -> relative(file) + " names " + drivingPortImports(file))
                .toList();

        // then
        assertThat(wide)
                .describedAs("one endpoint, one use case")
                .isEmpty();
    }

    private List<String> drivingPortImports(Path file) {
        return ourImports(file).stream()
                .filter(line -> line.contains(".ports.in."))
                .toList();
    }

    /** {@code import a.b.C;} and {@code import static a.b.C.D;} both yield the type path. */
    private static String importedType(String importLine) {
        return importLine
                .replace("import static ", "")
                .replace("import ", "")
                .replace(";", "")
                .strip();
    }

    private List<String> importsContaining(Stream<Path> layer, String... forbidden) {
        return layer
                .flatMap(file -> allImports(file).stream()
                        .filter(line -> Stream.of(forbidden).anyMatch(line::contains))
                        .map(line -> relative(file) + "  ->  " + line))
                .toList();
    }

    /**
     * Scoped to our own packages on purpose: a bare {@code .web.} would also catch
     * {@code org.springframework.web}, which is legitimate outside these layers.
     */
    private List<String> importsOfADrivingAdapter(Stream<Path> layer) {
        return layer
                .flatMap(file -> ourImports(file).stream()
                        .filter(line -> line.contains(".adapters.in."))
                        .map(line -> relative(file) + "  ->  " + line))
                .toList();
    }

    /** Abstract method declarations in an interface body: a signature ending in ");". */
    private static int declaredMethodCount(String source) {
        return (int) source.lines()
                .map(String::strip)
                .filter(line -> line.endsWith(");"))
                .filter(line -> !line.startsWith("import "))
                .filter(line -> !line.startsWith("*") && !line.startsWith("//"))
                .count();
    }

    // Every locator is checked non-empty by every_layer_is_populated: a rule over an empty set passes silently.
    private Stream<Path> drivingAdapters() {
        return filesUnder("adapters", "in");
    }

    private Stream<Path> drivingPorts() {
        return filesUnder("ports", "in");
    }

    private Stream<Path> interactors() {
        return filesUnderAny(new String[]{"application", "command"}, new String[]{"application", "query"})
                .filter(file -> file.getFileName().toString().endsWith("Service.java"));
    }

    private Stream<Path> frameworkFreeLayers() {
        return filesUnderAny(new String[]{"application"}, new String[]{"ports"});
    }

    @Test
    void should_populate_every_layer() {
        // given
        Map<String, Supplier<Stream<Path>>> locators = new java.util.LinkedHashMap<>();
        locators.put("driving adapters", this::drivingAdapters);
        locators.put("driving ports", this::drivingPorts);
        locators.put("interactors", this::interactors);
        locators.put("application and ports", this::frameworkFreeLayers);
        locators.put("domain", () -> filesUnder("domain"));
        locators.put("commands", () -> filesUnder("application", "command"));

        // when
        List<String> empty = locators.entrySet().stream()
                .filter(locator -> locator.getValue().get().findAny().isEmpty())
                .map(Map.Entry::getKey)
                .toList();

        // then
        assertThat(empty)
                .describedAs("a guard on the guards: a rule that scans an empty set reports success")
                .isEmpty();
    }

    private Stream<Path> filesUnderAny(String[]... alternatives) {
        return javaFilesUnder(ROOT).filter(file -> {
            for (String[] segments : alternatives)
                if (hasSegments(file, segments)) return true;
            return false;
        });
    }

    private Stream<Path> filesUnder(String... segments) {
        return javaFilesUnder(ROOT).filter(file -> hasSegments(file, segments));
    }

    private boolean hasSegments(Path file, String[] segments) {
        List<String> parts = new ArrayList<>();
        ROOT.relativize(file).forEach(part -> parts.add(part.toString()));
        for (int start = 0; start + segments.length <= parts.size(); start++) {
            boolean matched = true;
            for (int offset = 0; offset < segments.length; offset++)
                if (!parts.get(start + offset).equals(segments[offset])) {
                    matched = false;
                    break;
                }
            if (matched) return true;
        }
        return false;
    }

    private boolean named(Path file, String simpleName) {
        return file.getFileName().toString().equals(simpleName + ".java");
    }

    private String relative(Path file) {
        return ROOT.relativize(file).toString();
    }

    private List<String> ourImports(Path file) {
        return allImports(file).stream()
                .filter(line -> line.startsWith("import com.geekersjoel237.koracore."))
                .toList();
    }

    private List<String> allImports(Path file) {
        return read(file).lines()
                .map(String::strip)
                .filter(line -> line.startsWith("import "))
                .toList();
    }

    private static Stream<Path> javaFilesUnder(Path directory) {
        try {
            return Files.walk(directory)
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    // Collected eagerly: the walk's stream must close with the try block.
                    .toList().stream();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot walk " + directory, e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
    }
}
