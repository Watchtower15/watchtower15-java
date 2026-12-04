package com.watchtower15.spring.boot;

import java.util.Locale;
import java.util.Set;
import org.springframework.boot.actuate.endpoint.SanitizingFunction;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/**
 * Masks the three credentials wherever an actuator endpoint shows values, even with <code>
 * show-values: always</code>: the properties and the <code>WT15_*</code> variables.
 */
@AutoConfiguration
@ConditionalOnClass(SanitizingFunction.class)
public class WatchTower15SanitizingAutoConfiguration {
    private static final Set<String> CREDENTIALS =
            Set.of(
                    "watchtower15apikey",
                    "watchtower15metricstoken",
                    "watchtower15logstoken",
                    "wt15apikey",
                    "wt15metricstoken",
                    "wt15logstoken");

    /** Creates the auto-configuration. */
    public WatchTower15SanitizingAutoConfiguration() {}

    /** The function that masks the credentials' values. */
    @Bean
    public SanitizingFunction watchTower15SanitizingFunction() {
        return data -> isCredential(data.getKey()) ? data.withSanitizedValue() : data;
    }

    static boolean isCredential(String key) {
        StringBuilder normal = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = Character.toLowerCase(key.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                normal.append(c);
            }
        }
        String text = normal.toString().toLowerCase(Locale.ROOT);
        for (String credential : CREDENTIALS) {
            if (text.endsWith(credential)) {
                return true;
            }
        }
        return false;
    }
}
