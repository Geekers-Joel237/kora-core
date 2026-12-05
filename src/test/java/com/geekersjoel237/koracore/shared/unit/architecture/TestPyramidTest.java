package com.geekersjoel237.koracore.shared.unit.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class TestPyramidTest {

    private static final Path TESTS =
            Path.of("src", "test", "java", "com", "geekersjoel237", "koracore");

    private static final Set<String> MODULES = Set.of("auth", "payment", "shared");
    private static final Set<String> LEVELS = Set.of("unit", "integration", "contract", "e2e");
    private static final Set<String> MODULES_WITHOUT_CONTRACTS = Set.of("auth");

    @Test
    void should_place_every_test_on_a_level() {
        // given
        Stream<Path> testFiles = javaFilesUnder(TESTS);

        // when
        List<String> misplaced = testFiles
                .filter(file -> read(file).contains("@Test"))
                .filter(file -> !onSomeLevel(file))
                .map(TestPyramidTest::relative)
                .toList();

        // then
        assertThat(misplaced)
                .describedAs("a test class lives under <module>/{unit,integration,contract,e2e}/…")
                .isEmpty();
    }

    @Test
    void should_give_a_module_its_levels_and_nothing_else() {
        // given
        Set<String> modules = MODULES;

        // when
        List<String> strays = modules.stream()
                .flatMap(module -> childrenOf(TESTS.resolve(module)))
                .filter(path -> !LEVELS.contains(path.getFileName().toString()))
                .map(TestPyramidTest::relative)
                .toList();

        // then
        assertThat(strays)
                .describedAs("only unit, integration, contract and e2e sit directly under a module")
                .isEmpty();
    }

    @Test
    void should_start_no_context_on_the_unit_level() {
        // given
        Stream<Path> unitFiles = filesOnLevel("unit");

        // when
        List<String> offenders = unitFiles
                .filter(file -> mentionsAny(read(file),
                        "@SpringBootTest", "@DataJpaTest", "@Testcontainers", "PostgreSQLContainer"))
                .map(TestPyramidTest::relative)
                .toList();

        // then
        assertThat(offenders)
                .describedAs("unit tests run with no context, no container, no database")
                .isEmpty();
    }

    @Test
    void should_reach_no_database_and_no_server_on_the_contract_level() {
        // given
        Stream<Path> contractFiles = filesOnLevel("contract");

        // when
        List<String> offenders = contractFiles
                .filter(file -> mentionsAny(read(file),
                        "@SpringBootTest", "@DataJpaTest", "@Testcontainers", "PostgreSQLContainer",
                        "KoraPostgres", "RANDOM_PORT", "DEFINED_PORT", "TestRestTemplate", "@LocalServerPort"))
                .map(TestPyramidTest::relative)
                .toList();

        // then
        assertThat(offenders)
                .describedAs("a contract test stops at the driving ports: web slice only, no database, no server")
                .isEmpty();
    }

    @Test
    void should_start_no_web_server_on_the_integration_level() {
        // given
        Stream<Path> integrationFiles = filesOnLevel("integration");

        // when
        List<String> offenders = integrationFiles
                .filter(file -> mentionsAny(read(file),
                        "RANDOM_PORT", "DEFINED_PORT", "TestRestTemplate", "@LocalServerPort"))
                .map(TestPyramidTest::relative)
                .toList();

        // then
        assertThat(offenders)
                .describedAs("an integration test stops at the repository; HTTP belongs to e2e")
                .isEmpty();
    }

    @Test
    void should_populate_every_level_of_every_module() {
        // given
        List<String> expected = MODULES.stream()
                .flatMap(module -> LEVELS.stream().map(level -> module + "/" + level))
                .filter(level -> !MODULES_WITHOUT_CONTRACTS.stream().anyMatch(m -> level.equals(m + "/contract")))
                .toList();

        // when
        List<String> empty = expected.stream()
                .filter(level -> javaFilesUnder(TESTS.resolve(level)).findAny().isEmpty())
                .toList();

        // then
        assertThat(empty)
                .describedAs("a guard on the guards: an empty scan would pass every rule above in silence")
                .isEmpty();
    }

    private static boolean onSomeLevel(Path file) {
        String path = relative(file);
        return MODULES.stream().anyMatch(module ->
                LEVELS.stream().anyMatch(level -> path.startsWith(module + "/" + level + "/")));
    }

    /**
     * Skips this file. It names every annotation it forbids, so a rule that read its
     * own source would report itself and never anything else.
     */
    private static Stream<Path> filesOnLevel(String level) {
        return MODULES.stream()
                .flatMap(module -> javaFilesUnder(TESTS.resolve(module).resolve(level)))
                .filter(file -> !file.getFileName().toString().equals("TestPyramidTest.java"));
    }

    private static boolean mentionsAny(String source, String... needles) {
        for (String needle : needles)
            if (source.contains(needle)) return true;
        return false;
    }

    private static String relative(Path file) {
        return TESTS.relativize(file).toString().replace('\\', '/');
    }

    private static Stream<Path> childrenOf(Path directory) {
        if (!Files.isDirectory(directory)) return Stream.empty();
        try (Stream<Path> children = Files.list(directory)) {
            return children.toList().stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Stream<Path> javaFilesUnder(Path directory) {
        if (!Files.isDirectory(directory)) return Stream.empty();
        try (Stream<Path> walk = Files.walk(directory)) {
            return walk.filter(path -> path.toString().endsWith(".java")).toList().stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
