package com.dafywinf.acceptance.dsl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A DSL sentence's arguments: {@code "key: value"} strings, as in {@code stock.seed("sku: SKU-A", "available: 10")}.
 * A key may repeat ({@code line}). An unknown key, a missing required one, a repeated single one, or a malformed
 * argument throws, naming the sentence, so a typo in a spec fails loudly instead of being ignored.
 */
final class Args {

    private final String sentence;
    private final Map<String, List<String>> values = new LinkedHashMap<>();

    private Args(String sentence) {
        this.sentence = sentence;
    }

    /** Parses {@code args} for {@code sentence} (for example {@code stock.seed}), allowing only {@code keys}. */
    static Args parse(String sentence, Set<String> keys, String... args) {
        var parsed = new Args(sentence);
        for (var arg : args == null ? new String[0] : args) {
            var colon = arg == null ? -1 : arg.indexOf(':');
            if (colon < 1) {
                throw parsed.error("expected \"key: value\" but got \"" + arg + "\"");
            }
            var key = arg.substring(0, colon).strip();
            var value = arg.substring(colon + 1).strip();
            if (!keys.contains(key)) {
                throw parsed.error("unknown key \"" + key + "\"; expected one of " + keys);
            }
            if (value.isEmpty()) {
                throw parsed.error("\"" + key + "\" has no value");
            }
            parsed.values.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
        }
        return parsed;
    }

    String required(String key) {
        return optional(key).orElseThrow(() -> error("\"" + key + ": …\" is required"));
    }

    Optional<String> optional(String key) {
        var all = all(key);
        if (all.size() > 1) {
            throw error("\"" + key + "\" given " + all.size() + " times; expected once");
        }
        return all.stream().findFirst();
    }

    int requiredInt(String key) {
        return toInt(key, required(key));
    }

    Optional<Integer> optionalInt(String key) {
        return optional(key).map(v -> toInt(key, v));
    }

    List<String> all(String key) {
        return values.getOrDefault(key, List.of());
    }

    IllegalArgumentException error(String problem) {
        return new IllegalArgumentException(sentence + ": " + problem);
    }

    private int toInt(String key, String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw error("\"" + key + "\" must be a whole number but was \"" + value + "\"");
        }
    }
}
