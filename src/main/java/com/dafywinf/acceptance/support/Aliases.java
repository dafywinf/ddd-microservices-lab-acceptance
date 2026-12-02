package com.dafywinf.acceptance.support;

import io.qameta.allure.Allure;

import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Per-test names for SKUs and order IDs. A spec says {@code SKU-A}; the system sees {@code SKU-A-1a2b3c4d}.
 * <p>
 * {@code /inventory/seed} overwrites, and SIT keeps data across runs, so without aliasing two specs (or two runs)
 * would fight over the same SKU. With it, specs can share one set of containers or one SIT and run in parallel.
 * The suffix is 8 hex digits, not 4, because SIT data accumulates across every run: with 4, two specs would likely
 * collide after a few hundred tests.
 * <p>
 * The same name always maps to the same alias within a test; a value that is already an alias is returned as is.
 * Each alias is recorded as an Allure parameter when first used, so the report shows which data a spec touched. The
 * parameter is excluded from Allure's test identity, so the random suffix doesn't break history across runs.
 */
public final class Aliases {

    private final String suffix;
    private final Map<String, String> aliases = new LinkedHashMap<>();

    private Aliases(String suffix) {
        this.suffix = suffix;
    }

    /** A new set of aliases with a random suffix: one per test. */
    public static Aliases forNewTest() {
        var bytes = new byte[4];
        ThreadLocalRandom.current().nextBytes(bytes);
        return new Aliases(HexFormat.of().formatHex(bytes));
    }

    /** For tests of the aliasing itself. */
    static Aliases withSuffix(String suffix) {
        return new Aliases(suffix);
    }

    /** The system's name for {@code name} in this test. */
    public String of(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (name.endsWith("-" + suffix)) {
            return name;
        }
        return aliases.computeIfAbsent(name, n -> {
            var alias = n + "-" + suffix;
            Allure.parameter(n, alias, true);
            return alias;
        });
    }

    public String suffix() {
        return suffix;
    }

    /** Spec name to system name, in first-use order. */
    public Map<String, String> all() {
        return Collections.unmodifiableMap(aliases);
    }
}
