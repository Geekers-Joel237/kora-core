package com.geekersjoel237.koracore.shared.contract;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import static com.geekersjoel237.koracore.shared.contract.ContractSnapshot.read;

public final class OpenApiContracts {

    private OpenApiContracts() {
    }

    public static Map<String, Set<String>> declared(JsonNode specification) {
        Map<String, Set<String>> responses = new TreeMap<>();
        specification.get("paths").properties().forEach(path ->
                path.getValue().properties().forEach(operation -> {
                    String key = operation.getKey().toUpperCase() + " " + path.getKey();
                    operation.getValue().get("responses").properties().forEach(response -> {
                        JsonNode content = response.getValue().get("content");
                        if (content == null)
                            responses.computeIfAbsent(key, k -> new TreeSet<>()).add(response.getKey() + " (no body)");
                        else
                            content.propertyNames().forEach(mediaType -> responses
                                    .computeIfAbsent(key, k -> new TreeSet<>())
                                    .add(response.getKey() + " " + mediaType));
                    });
                }));
        return responses;
    }

    public static Map<String, Set<String>> observed(Path contracts, JsonNode specification) {
        List<String> templates = new ArrayList<>();
        specification.get("paths").propertyNames().forEach(templates::add);
        Map<String, Set<String>> responses = new TreeMap<>();
        try (Stream<Path> files = Files.walk(contracts)) {
            files.filter(file -> file.toString().endsWith(".json"))
                    .filter(file -> !file.toString().endsWith(".received.json"))
                    .map(file -> read(file))
                    .forEach(contract -> responses
                            .computeIfAbsent(declaredOperation(contract.get("operation").asString(), templates), k -> new TreeSet<>())
                            .add(contract.get("status").asInt() + " " + contract.get("contentType").asString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return responses;
    }

    private static String declaredOperation(String operation, List<String> templates) {
        String method = operation.substring(0, operation.indexOf(' '));
        String path = operation.substring(operation.indexOf(' ') + 1);
        return templates.stream()
                .filter(template -> path.matches(template.replaceAll("\\{[^/]+}", "[^/]+")))
                .findFirst()
                .map(template -> method + " " + template)
                .orElse(operation);
    }
}
