package com.watchtower15.spring.boot.test;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.test.context.TestPropertySource;

/**
 * Sets <code>watchtower15.fake=true</code> for a test class: the client, the aggregator, the log
 * appenders and the registry then work on fakes, and nothing is sent.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@TestPropertySource(properties = "watchtower15.fake=true")
public @interface AutoConfigureWatchTower15Fake {}
