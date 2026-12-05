package com.dafywinf.acceptance;

import com.dafywinf.acceptance.dsl.Orders;
import com.dafywinf.acceptance.dsl.Placements;
import com.dafywinf.acceptance.dsl.Stock;
import com.dafywinf.acceptance.env.ComponentEnvironment;
import com.dafywinf.acceptance.env.Drivers;
import com.dafywinf.acceptance.support.Aliases;
import com.dafywinf.acceptance.tiers.TierCondition;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Base class of every spec. JUnit creates a new instance per test, so each test gets its own {@link #aliases} and
 * its own DSL objects. Specs talk to the system only through the DSL: {@link #stock} and {@link #orders}.
 * <p>
 * {@link ComponentEnvironment} starts the component tier's containers, once per run, for the first component spec,
 * and connects the DSL to them before each component test. Until something connects it, the DSL throws on use.
 */
@ExtendWith({TierCondition.class, ComponentEnvironment.class})
public abstract class AcceptanceSpec {

    protected final Aliases aliases = Aliases.forNewTest();
    protected Stock stock;
    protected Orders orders;

    protected AcceptanceSpec() {
        connect(Drivers.unavailable());
    }

    /** Points this test's DSL at an environment's drivers. Called by the environment extensions; specs never call it. */
    public final void connect(Drivers drivers) {
        var placements = new Placements();
        stock = new Stock(aliases, drivers.inventoryApi(), drivers.inventoryEvents(), placements);
        orders = new Orders(aliases, drivers.orderPlacement(), drivers.orderRedelivery(), drivers.inventoryEvents(), placements);
    }
}
