package io.tidecheck.feature.mcp.application;

import io.tidecheck.feature.scanning.domain.Severity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.Locale;

/** Argument parsing shared by the MCP tool classes. */
public final class McpArgs {

    private McpArgs() {
    }

    public static ObjectNode object(ObjectMapper mapper) {
        return mapper.createObjectNode();
    }

    public static void put(ObjectMapper mapper, ObjectNode node, String key, Object value) {
        if (value != null) {
            node.set(key, mapper.valueToTree(value));
        }
    }

    public static String text(JsonNode args, String key) {
        String value = optionalText(args, key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return value;
    }

    public static String optionalText(JsonNode args, String key) {
        if (args == null || !args.hasNonNull(key)) {
            return null;
        }
        String text = args.get(key).asText("");
        return text.isBlank() ? null : text.trim();
    }

    public static long requiredLong(JsonNode args, String key) {
        if (args == null || !args.hasNonNull(key) || !args.get(key).canConvertToLong()) {
            throw new IllegalArgumentException(key + " must be a positive integer");
        }
        long value = args.get(key).asLong();
        if (value <= 0) {
            throw new IllegalArgumentException(key + " must be a positive integer");
        }
        return value;
    }

    public static List<Long> longList(JsonNode args, String key) {
        List<Long> result = new ArrayList<>();
        if (args != null && args.has(key) && args.get(key).isArray()) {
            for (JsonNode item : args.get(key)) {
                if (item.canConvertToLong() && item.asLong() > 0) {
                    result.add(item.asLong());
                }
            }
        }
        return result;
    }

    public static List<String> stringList(JsonNode args, String key) {
        List<String> result = new ArrayList<>();
        if (args != null && args.has(key) && args.get(key).isArray()) {
            for (JsonNode item : args.get(key)) {
                String value = item.asText("").trim();
                if (!value.isBlank()) {
                    result.add(value);
                }
            }
        }
        return result;
    }

    public static Finding.Severity severity(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Finding.Severity.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown severity: " + value, exception);
        }
    }

    /**
     * Parses an ISO-8601 instant or offset date-time; blank or missing values become {@code null}.
     */
    public static Instant instant(String key, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
            // Accept an offset date-time such as 2026-01-01T00:00:00+01:00 as well.
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(
                    key + " must be an ISO-8601 instant, e.g. 2026-01-01T00:00:00Z", exception);
        }
    }

    /**
     * Unions a single severity value with a comma-separated severity list, ignoring blanks and
     * duplicates. An empty result means no severity filter.
     */
    public static Set<Finding.Severity> severities(String single, String list) {
        Set<Finding.Severity> result = new LinkedHashSet<>();
        Finding.Severity first = severity(single);
        if (first != null) {
            result.add(first);
        }
        if (list != null) {
            for (String token : list.split(",")) {
                Finding.Severity parsed = severity(token);
                if (parsed != null) {
                    result.add(parsed);
                }
            }
        }
        return result;
    }

    public static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** Parses a UUID argument; blank or missing values become {@code null}. */
    public static UUID parseUuid(String value) {
        return value == null || value.isBlank() ? null : UUID.fromString(value);
    }
}
