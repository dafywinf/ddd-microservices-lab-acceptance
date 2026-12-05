package com.dafywinf.acceptance.tiers;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;

import java.lang.reflect.AnnotatedElement;
import java.util.Arrays;
import java.util.Optional;

/**
 * Decides whether a spec runs in this tier. Read as JUnit configuration parameters, so system properties work
 * ({@code mvn verify -Dsut.tier=component -Dsut.service=inventory-service}):
 * <ul>
 *   <li>{@code sut.tier}: {@code component} (default) or {@code subsystem};</li>
 *   <li>{@code sut.service}: component tier only; empty means every service.</li>
 * </ul>
 * A spec with {@link Component} runs at the component tier for a matching service; one with {@link Subsystem} runs
 * at the subsystem tier. A test has the tiers of its method and its class combined. A skipped spec reports why.
 */
public class TierCondition implements ExecutionCondition {

    public static final String TIER = "sut.tier";
    static final String SERVICE = "sut.service";

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        // Decide per test method, never for a whole class: a method can add a tier to its class's (a @Component spec
        // with one @Subsystem test), and per-test decisions report each skipped spec individually
        var element = context.getElement().orElse(null);
        if (!(element instanceof java.lang.reflect.Method)) {
            return ConditionEvaluationResult.enabled("decided per test");
        }
        var component = find(element, Component.class);
        var subsystem = find(element, Subsystem.class);
        if (component.isEmpty() && subsystem.isEmpty()) {
            return ConditionEvaluationResult.enabled("not tied to a tier");
        }

        var tier = context.getConfigurationParameter(TIER).filter(s -> !s.isBlank()).orElse("component");
        return switch (tier) {
            case "component" -> component
                    .map(c -> forService(c, context.getConfigurationParameter(SERVICE).orElse("")))
                    .orElse(ConditionEvaluationResult.disabled("subsystem-only spec; " + TIER + "=component"));
            case "subsystem" -> subsystem.isPresent()
                    ? ConditionEvaluationResult.enabled("subsystem spec")
                    : ConditionEvaluationResult.disabled("component-only spec; " + TIER + "=subsystem");
            default -> throw new IllegalStateException(
                    TIER + " must be 'component' or 'subsystem', not '" + tier + "'");
        };
    }

    private static ConditionEvaluationResult forService(Component component, String service) {
        if (service.isBlank() || Arrays.asList(component.value()).contains(service)) {
            return ConditionEvaluationResult.enabled("component spec for " + String.join(", ", component.value()));
        }
        return ConditionEvaluationResult.disabled(
                "component spec for " + String.join(", ", component.value()) + "; " + SERVICE + "=" + service);
    }

    /** The annotation on the method, else on its class (the class annotation is how a whole spec is tiered). */
    private static <A extends java.lang.annotation.Annotation> Optional<A> find(AnnotatedElement element, Class<A> type) {
        var direct = AnnotationSupport.findAnnotation(element, type);
        if (direct.isPresent()) {
            return direct;
        }
        return AnnotationSupport.findAnnotation(((java.lang.reflect.Method) element).getDeclaringClass(), type);
    }
}
