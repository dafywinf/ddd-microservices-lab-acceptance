package com.dafywinf.acceptance.tiers;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The spec runs at the component tier: against one service's image under Testcontainers, with fakes for its
 * neighbours. {@code value} names the service(s) it specifies, for example {@code @Component("inventory-service")}.
 * Runs when {@code sut.tier=component} and {@code sut.service} is empty or one of {@code value}.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@Tag("component")
@ExtendWith(TierCondition.class)
public @interface Component {

    String[] value();
}
