package com.watchtower15.spring.boot;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Logs are on and a logs token is set, as a property or as <code>WT15_LOGS_TOKEN</code>; fake mode
 * needs no token.
 */
final class LogsPipeCondition implements Condition {
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Environment environment = context.getEnvironment();
        Boolean enabled = environment.getProperty("watchtower15.logs.enabled", Boolean.class);
        if (enabled != null && !enabled) {
            return false;
        }
        Boolean fake = environment.getProperty("watchtower15.fake", Boolean.class);
        if (fake != null && fake) {
            return true;
        }
        String token = environment.getProperty("watchtower15.logs-token");
        if (token == null || token.isBlank()) {
            token = environment.getProperty("WT15_LOGS_TOKEN");
        }
        return token != null && !token.isBlank();
    }
}
