package io.micrometer.core.instrument.step;

import java.lang.reflect.Field;

/**
 * Reaches what Micrometer's own scheduler does on its real timer, so a test on a mock clock can
 * stand where a running registry stands: the meters rolled over at a step boundary, and a scheduled
 * publish that has run.
 */
public final class RegistryProbe {
    private RegistryProbe() {}

    /** The meter polling that runs at each step boundary. */
    public static void rollover(StepMeterRegistry registry) {
        registry.pollMetersToRollover();
    }

    /** Records that a scheduled publish started at the instant, as the scheduler's own does. */
    public static void scheduledPublishStartedAt(StepMeterRegistry registry, long wallTime)
            throws ReflectiveOperationException {
        Field field =
                io.micrometer.core.instrument.push.PushMeterRegistry.class.getDeclaredField(
                        "lastScheduledPublishStartTime");
        field.setAccessible(true);
        field.setLong(registry, wallTime);
    }
}
