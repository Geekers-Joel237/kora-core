package com.geekersjoel237.koracore.shared.unit.architecture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

// docs/development/local-setup.md §6: no fallback for a secret, no env var missing from .env.example.
class ConfigurationHygieneTest {

    private static final Path MAIN_RESOURCES = Path.of("src", "main", "resources");
    private static final Path ENV_EXAMPLE = Path.of(".env.example");
    private static final Path REPOSITORY_ROOT = Path.of(".");

    /**
     * Keys that carry a credential, matched on the whole key so that
     * {@code access-token-expiration-minutes} — which merely contains "token" —
     * is not mistaken for one.
     */
    private static final Pattern CREDENTIAL_KEY =
            Pattern.compile("(?i)^(.*[._\\-])?(password|secret|token|api[-_]?key)$");

    /** A value that is exactly one placeholder and nothing else. */
    private static final Pattern PURE_PLACEHOLDER =
            Pattern.compile("^['\"]?\\$\\{[A-Za-z0-9_.\\-]+}['\"]?$");

    /** The command that generates the value, in angle brackets: {@code <openssl rand -hex 16>}. */
    private static final Pattern OBVIOUS_PLACEHOLDER = Pattern.compile("^<[^<>\\s][^<>]*>$");

    /** {@code ${VAR:fallback}} — the capture group is non-empty only when a fallback exists. */
    private static final Pattern PLACEHOLDER_WITH_FALLBACK =
            Pattern.compile("\\$\\{[A-Za-z0-9_.\\-]+:([^}]*)}");

    /** Any {@code ${VAR}} or {@code ${VAR:...}} whose name looks like an environment variable. */
    private static final Pattern ENV_PLACEHOLDER =
            Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*)(?::[^}]*)?}");

    static Optional<String> sensitiveFallback(String line) {
        String trimmed = line.strip();
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
            return Optional.empty();
        }
        int separator = indexOfSeparator(trimmed);
        if (separator < 0) {
            return Optional.empty();
        }
        String key = trimmed.substring(0, separator).strip();
        String value = trimmed.substring(separator + 1).strip();
        if (!CREDENTIAL_KEY.matcher(key).matches()) {
            return Optional.empty();
        }
        Matcher matcher = PLACEHOLDER_WITH_FALLBACK.matcher(value);
        while (matcher.find()) {
            if (!matcher.group(1).isEmpty()) {
                return Optional.of(key + " declares the fallback '" + matcher.group(1) + "'");
            }
        }
        return Optional.empty();
    }

    /**
     * The check that actually protects Compose: a fallback is only one way to leak
     * a credential, writing it straight into the file is the other.
     *
     * @return why this line hard-codes a credential, or empty if it is clean.
     */
    static Optional<String> hardcodedCredential(String line) {
        String trimmed = line.strip();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            return Optional.empty();
        }
        int separator = indexOfSeparator(trimmed);
        if (separator < 0) {
            return Optional.empty();
        }
        String key = trimmed.substring(0, separator).strip();
        // YAML sequence form: - 'PGADMIN_DEFAULT_PASSWORD=${...}'
        if (key.startsWith("-")) key = key.substring(1).strip();
        if (key.startsWith("'") || key.startsWith("\"")) key = key.substring(1);
        String value = trimmed.substring(separator + 1).strip();
        if (!CREDENTIAL_KEY.matcher(key).matches() || value.isEmpty()) {
            return Optional.empty();
        }
        if (PURE_PLACEHOLDER.matcher(value).matches()) {
            return Optional.empty();
        }
        return Optional.of(key + " holds the literal value '" + value + "'");
    }

    private static int indexOfSeparator(String line) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '=' || c == ':') return i;
            if (c == '$' || c == '{') return -1;
        }
        return -1;
    }

    @Test
    void should_declare_no_fallback_for_a_sensitive_property() {
        // given
        List<Path> files = configurationFiles();

        // when
        List<String> offenders = new ArrayList<>();
        for (Path file : files) {
            List<String> lines = readLines(file);
            for (int i = 0; i < lines.size(); i++) {
                int lineNumber = i + 1;
                sensitiveFallback(lines.get(i))
                        .ifPresent(reason -> offenders.add(file + ":" + lineNumber + "  →  " + reason));
            }
        }

        // then
        assertThat(offenders)
                .withFailMessage("""
                        A sensitive property declares a fallback value.
                        A fallback means a clone without .env starts anyway — with a credential
                        that is readable in the repository. Use ${VAR} with no default so the
                        boot fails instead, and put the example value in .env.example.
                        Offending lines:
                          %s""", String.join("\n  ", offenders))
                .isEmpty();
    }

    @Test
    void should_document_every_referenced_variable_in_env_example() {
        // given
        Set<String> documented = envExampleKeys();
        List<Path> files = configurationFiles();

        // when
        Set<String> missing = new LinkedHashSet<>();
        for (Path file : files) {
            Matcher matcher = ENV_PLACEHOLDER.matcher(String.join("\n", readLines(file)));
            while (matcher.find()) {
                String variable = matcher.group(1);
                if (!documented.contains(variable)) {
                    missing.add(variable + "  (referenced in " + file + ")");
                }
            }
        }

        // then
        assertThat(missing)
                .withFailMessage("""
                        Environment variables are referenced but absent from .env.example.
                        Anyone cloning the repository would copy .env.example and fail to start.
                        Add them, with a non-functional example value for anything secret.
                        Missing:
                          %s""", String.join("\n  ", missing))
                .isEmpty();
    }

    @Test
    void should_cover_at_least_one_configuration_file() {
        // given
        Path resources = MAIN_RESOURCES;

        // when
        List<Path> files = configurationFiles();

        // then
        assertThat(files)
                .withFailMessage("No configuration file found under %s — both guards would pass vacuously.",
                        resources.toAbsolutePath())
                .isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "kora.security.jwt.secret=${JWT_SECRET:kora-core-default-secret-key-must-be-32-chars!}",
            "spring.datasource.password=${POSTGRES_PASSWORD:root}",
            "  spring.mail.password = ${MAIL_PASSWORD:hunter2}  ",
            "provider.api-key=${PROVIDER_API_KEY:sk-live-abc}",
            "some.access.token=${TOKEN:abc}",
            "SPRING_DATASOURCE_PASSWORD:${PG_PASSWORD:root}"
    })
    void should_detect_a_sensitive_fallback(String line) {
        // given
        String candidate = line;

        // when
        Optional<String> flagged = sensitiveFallback(candidate);

        // then
        assertThat(flagged)
                .withFailMessage("'%s' should have been flagged.", line)
                .isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "kora.security.jwt.secret=${JWT_SECRET}",
            "spring.datasource.password=${POSTGRES_PASSWORD}",
            "spring.mail.password=${MAIL_PASSWORD:}",
            "# kora.security.jwt.secret=${JWT_SECRET:disabled-example}",
            "server.port=${SERVER_PORT:8081}",
            "spring.datasource.url=jdbc:postgresql://${DB_HOST}:${DB_PORT}/${POSTGRES_DB}",
            "spring.application.name=kora-core",
            "",
            "   "
    })
    void should_accept_a_clean_line(String line) {
        // given
        String candidate = line;

        // when
        Optional<String> flagged = sensitiveFallback(candidate);

        // then
        assertThat(flagged)
                .withFailMessage("'%s' should NOT have been flagged.", line)
                .isEmpty();
    }

    @Test
    void should_hard_code_no_credential() {
        // given
        List<Path> files = configurationFiles();

        // when
        List<String> offenders = new ArrayList<>();
        for (Path file : files) {
            List<String> lines = readLines(file);
            for (int i = 0; i < lines.size(); i++) {
                int lineNumber = i + 1;
                hardcodedCredential(lines.get(i))
                        .ifPresent(reason -> offenders.add(file + ":" + lineNumber + "  →  " + reason));
            }
        }

        // then
        assertThat(offenders)
                .withFailMessage("""
                        A credential is written directly into a configuration file.
                        Move the value to .env and reference it as ${VAR} with no default.
                        Offending lines:
                          %s""", String.join("\n  ", offenders))
                .isEmpty();
    }

    @Test
    void should_carry_no_usable_credential_in_the_example_files() {
        // given
        List<Path> files = List.of(ENV_EXAMPLE);

        // when
        List<String> offenders = new ArrayList<>();
        for (Path file : files) {
            List<String> lines = readLines(file);
            for (int i = 0; i < lines.size(); i++) {
                String trimmed = lines.get(i).strip();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                int equals = trimmed.indexOf('=');
                if (equals <= 0) continue;
                String key = trimmed.substring(0, equals).strip();
                String value = trimmed.substring(equals + 1).strip();
                if (!CREDENTIAL_KEY.matcher(key).matches() || value.isEmpty()) continue;
                if (!isGeneratorPlaceholder(value)) {
                    offenders.add(file + ":" + (i + 1) + "  →  " + key + " = '" + value + "'");
                }
            }
        }

        // then
        assertThat(offenders)
                .withFailMessage("""
                        A versioned example file carries a credential that could be used as-is.
                        Example values are the command that generates them, in angle brackets —
                        <openssl rand -hex 16> — so nobody ships one by accident and anyone can
                        make a real one.
                        Offending lines:
                          %s""", String.join("\n  ", offenders))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "      PGADMIN_DEFAULT_PASSWORD: root",
            "      - 'PGADMIN_DEFAULT_PASSWORD=root'",
            "      POSTGRES_PASSWORD: hunter2",
            "kora.security.jwt.secret=kora-core-default-secret-key-must-be-32-chars!",
            "      secret: some-literal-key"
    })
    void should_detect_a_hard_coded_credential(String line) {
        // given
        String candidate = line;

        // when
        Optional<String> flagged = hardcodedCredential(candidate);

        // then
        assertThat(flagged)
                .withFailMessage("'%s' should have been flagged.", line)
                .isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "      PGADMIN_DEFAULT_PASSWORD: ${PGADMIN_DEFAULT_PASSWORD}",
            "      - 'POSTGRES_PASSWORD=${POSTGRES_PASSWORD}'",
            "      secret: ${JWT_SECRET}",
            "      access-token-expiration-minutes: 15",
            "      refresh-token-expiration-days: 7",
            "      spring.mail.password:",
            "    image: 'postgres:17.7-alpine'",
            "# PGADMIN_DEFAULT_PASSWORD: root"
    })
    void should_accept_a_line_without_a_hard_coded_credential(String line) {
        // given
        String candidate = line;

        // when
        Optional<String> flagged = hardcodedCredential(candidate);

        // then
        assertThat(flagged)
                .withFailMessage("'%s' should NOT have been flagged.", line)
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"<openssl rand -hex 16>", "<openssl rand -base64 48>"})
    void should_accept_the_command_that_generates_the_value_as_an_example(String value) {
        // given
        String example = value;

        // when
        boolean accepted = isGeneratorPlaceholder(example);

        // then
        assertThat(accepted).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CHANGE_ME_local_only", "REPLACE_ME", "hunter2", "<>", "< >",
            "prefix-<openssl rand -hex 16>", "<openssl rand -hex 16>-suffix"})
    void should_refuse_anything_else_as_an_example_value(String value) {
        // given
        String example = value;

        // when
        boolean accepted = isGeneratorPlaceholder(example);

        // then
        assertThat(accepted).isFalse();
    }

    private static boolean isGeneratorPlaceholder(String value) {
        return OBVIOUS_PLACEHOLDER.matcher(value).matches();
    }

    /** Both formats are scanned: the repository is YAML today, and .properties would win if reintroduced. */
    private static boolean isConfigurationFile(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".yaml") || name.endsWith(".yml") || name.endsWith(".properties");
    }

    private static List<Path> configurationFiles() {
        assertThat(MAIN_RESOURCES)
                .withFailMessage("Resource directory not found at %s — tests must run from the project root.",
                        MAIN_RESOURCES.toAbsolutePath())
                .isDirectory();
        List<Path> files = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(MAIN_RESOURCES)) {
            paths.filter(Files::isRegularFile)
                    .filter(ConfigurationHygieneTest::isConfigurationFile)
                    .forEach(files::add);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot walk " + MAIN_RESOURCES.toAbsolutePath(), e);
        }
        // The Compose files carry database and pgAdmin credentials. Leaving them
        // out is how a hard-coded password walks back in unnoticed.
        try (Stream<Path> paths = Files.list(REPOSITORY_ROOT)) {
            paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().matches("docker-compose.*\\.ya?ml"))
                    .forEach(files::add);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list " + REPOSITORY_ROOT.toAbsolutePath(), e);
        }
        return files.stream().sorted().toList();
    }

    private static Set<String> envExampleKeys() {
        return envKeys(ENV_EXAMPLE);
    }

    private static Set<String> envKeys(Path envFile) {
        assertThat(envFile)
                .withFailMessage("%s not found — it is the contract every clone relies on.",
                        envFile.toAbsolutePath())
                .isRegularFile();
        Set<String> keys = new LinkedHashSet<>();
        for (String line : readLines(envFile)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            int equals = trimmed.indexOf('=');
            if (equals > 0) keys.add(trimmed.substring(0, equals).strip());
        }
        return keys;
    }

    private static List<String> readLines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file.toAbsolutePath(), e);
        }
    }
}
