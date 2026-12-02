package com.dafywinf.acceptance.tiers;

import org.junit.jupiter.api.Tag;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Specifies behaviour the services don't have yet: a red spec. It still runs, and is expected to fail.
 * <ul>
 *   <li>Spec-repo red-check (T10): every pending spec must fail against the latest released images, proving it can
 *       detect the gap; every other spec must pass.</li>
 *   <li>Service CI (T11): pending specs run for information only (excluded from the gate with
 *       {@code -DexcludedGroups=pending}), and the job lists any that now pass.</li>
 * </ul>
 * Once a release makes it pass, the builder removes the annotation in a follow-up PR (T16).
 * {@code value} says what's missing, for example the task that will implement it.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Tag("pending")
public @interface Pending {

    /** What the service lacks, for example "T14: RFC 9457 error contract". */
    String value();
}
