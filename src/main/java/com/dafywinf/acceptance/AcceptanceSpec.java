package com.dafywinf.acceptance;

import com.dafywinf.acceptance.support.Aliases;
import com.dafywinf.acceptance.tiers.TierCondition;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Base class of every spec. JUnit creates a new instance per test, so each test gets its own {@link #aliases}.
 * The DSL (stock, orders) is added here as it's built (T08, T12); specs talk to the system only through it.
 */
@ExtendWith(TierCondition.class)
public abstract class AcceptanceSpec {

    protected final Aliases aliases = Aliases.forNewTest();
}
