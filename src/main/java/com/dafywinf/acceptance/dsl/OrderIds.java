package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.support.Aliases;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One test's order names and their IDs in the system, shared by its {@link Orders} and {@link Stock}. A spec says
 * {@code o1}; the system knows the order as the ID order-service assigned when the DSL created it, or, where the
 * harness chooses IDs (inventory-service's component tier), as {@code o1}'s alias. An order the test never placed
 * (to look up an unknown order, say) is also its alias, which no service has seen.
 */
public final class OrderIds {

    private final Aliases aliases;
    private final Map<String, String> ids = new ConcurrentHashMap<>();
    private final Set<String> drafts = ConcurrentHashMap.newKeySet();

    public OrderIds(Aliases aliases) {
        this.aliases = aliases;
    }

    /** The system's ID for order {@code name}. */
    String of(String name) {
        return ids.getOrDefault(name, aliases.of(name));
    }

    /** Whether order {@code name} is a draft this test created ({@code orders.create}) and hasn't placed yet. */
    boolean draft(String name) {
        return drafts.contains(name);
    }

    void created(String name, String id) {
        ids.put(name, id);
        drafts.add(name);
    }

    void placed(String name, String id) {
        ids.put(name, id);
        drafts.remove(name);
    }
}
