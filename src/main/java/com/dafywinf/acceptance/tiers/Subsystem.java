package com.dafywinf.acceptance.tiers;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The spec runs at the subsystem tier: against the deployed services in SIT, through REST and the two topics.
 * Runs when {@code sut.tier=subsystem}. A spec can carry both this and {@link Component}; only the drivers differ.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@Tag("subsystem")
@ExtendWith(TierCondition.class)
public @interface Subsystem {
}
