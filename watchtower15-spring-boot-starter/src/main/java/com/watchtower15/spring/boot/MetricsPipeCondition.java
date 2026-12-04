package com.watchtower15.spring.boot;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * A metrics token is set, as a property or as <code>WT15_METRICS_TOKEN</code>, and metrics are on.
 */
final class MetricsPipeCondition implements Condition {
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        org.springframework.core.env.Environment environment = context.getEnvironment();
        Boolean enabled = environment.getProperty("watchtower15.metrics.enabled", Boolean.class);
        if (enabled != null && !enabled) {
            return false;
        }
        String token = environment.getProperty("watchtower15.metrics-token");
        if (token == null || token.isBlank()) {
            token = environment.getProperty("WT15_METRICS_TOKEN");
        }
        return token != null && !token.isBlank();
    }
}
