package com.dafywinf.acceptance.env;

import com.dafywinf.acceptance.drivers.InventoryApi;
import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.InventoryScript;
import com.dafywinf.acceptance.drivers.OrderApi;
import com.dafywinf.acceptance.drivers.OrderPlacedEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;

import java.lang.reflect.Proxy;

/**
 * The drivers an environment gives the DSL. Each tier fills in what it can drive; the rest throw on use, saying the
 * sentence doesn't apply at this tier, rather than talking to nothing.
 * <ul>
 *   <li>inventory-service component tier: {@code inventoryApi}, Kafka {@code orderPlacement},
 *       {@code orderPlacedEvents}, {@code inventoryEvents};</li>
 *   <li>order-service component tier: {@code orderApi}, REST {@code orderPlacement}, {@code inventoryScript} (the
 *       fake inventory), and {@code inventoryEvents} (the fake's replies);</li>
 *   <li>subsystem tier: REST for both services ({@code orderPlacement} through order-service), and observers on both
 *       topics: {@code orderPlacedEvents} (what order-service published) and {@code inventoryEvents}. The
 *       {@code inventoryScript} only reports the published lines: the real inventory-service answers.</li>
 * </ul>
 */
public record Drivers(InventoryApi inventoryApi,
                      OrderApi orderApi,
                      OrderPlacement orderPlacement,
                      OrderPlacedEvents orderPlacedEvents,
                      InventoryEvents inventoryEvents,
                      InventoryScript inventoryScript) {

    /** No driver at all: for a test no environment runs (an untiered harness test, or a tier this run didn't select). */
    public static Drivers unavailable() {
        return none("No environment is running for this test. Tag the spec @Component(\"<service>\") and/or "
                + "@Subsystem, and run that tier");
    }

    /** None yet; add the tier's drivers with the {@code with} methods. The others throw, naming {@code tier}. */
    static Drivers forTier(String tier) {
        return none("This sentence doesn't apply at " + tier + ": its driver isn't available there");
    }

    Drivers with(InventoryApi d) {
        return new Drivers(d, orderApi, orderPlacement, orderPlacedEvents, inventoryEvents, inventoryScript);
    }

    Drivers with(OrderApi d) {
        return new Drivers(inventoryApi, d, orderPlacement, orderPlacedEvents, inventoryEvents, inventoryScript);
    }

    Drivers with(OrderPlacement d) {
        return new Drivers(inventoryApi, orderApi, d, orderPlacedEvents, inventoryEvents, inventoryScript);
    }

    Drivers with(OrderPlacedEvents d) {
        return new Drivers(inventoryApi, orderApi, orderPlacement, d, inventoryEvents, inventoryScript);
    }

    Drivers with(InventoryEvents d) {
        return new Drivers(inventoryApi, orderApi, orderPlacement, orderPlacedEvents, d, inventoryScript);
    }

    Drivers with(InventoryScript d) {
        return new Drivers(inventoryApi, orderApi, orderPlacement, orderPlacedEvents, inventoryEvents, d);
    }

    private static Drivers none(String why) {
        return new Drivers(missing(InventoryApi.class, why), missing(OrderApi.class, why),
                missing(OrderPlacement.class, why), missing(OrderPlacedEvents.class, why),
                missing(InventoryEvents.class, why), missing(InventoryScript.class, why));
    }

    /** A driver whose every method throws {@code why}. */
    private static <T> T missing(Class<T> type, String why) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "toString" -> "unavailable " + type.getSimpleName();
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                };
            }
            throw new IllegalStateException(why + " (" + type.getSimpleName() + "." + method.getName() + ")");
        }));
    }
}
