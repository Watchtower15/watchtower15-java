package com.watchtower15.internal;

/**
 * The seam over the JVM's shutdown hooks: a test replaces it to see a hook added and to make the
 * removal fail as it does while the JVM is shutting down.
 */
public final class ShutdownHooks {
    /** What adds and removes a hook. */
    public interface Registry {
        /** Adds the hook. */
        void add(Thread hook);

        /** Removes the hook; true when it was there. */
        boolean remove(Thread hook);
    }

    private static final Registry JVM =
            new Registry() {
                @Override
                public void add(Thread hook) {
                    Runtime.getRuntime().addShutdownHook(hook);
                }

                @Override
                public boolean remove(Thread hook) {
                    return Runtime.getRuntime().removeShutdownHook(hook);
                }
            };

    private static volatile Registry registry = JVM;

    private ShutdownHooks() {}

    /** Replaces the registry; null restores the JVM's. */
    public static void use(@org.jspecify.annotations.Nullable Registry replacement) {
        registry = replacement == null ? JVM : replacement;
    }

    /** Adds a hook; a JVM that is already shutting down refuses, and nothing is thrown. */
    public static boolean add(Thread hook) {
        try {
            registry.add(hook);
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** Removes a hook; during the JVM's shutdown the removal is refused, and that is ignored. */
    public static void remove(Thread hook) {
        try {
            registry.remove(hook);
        } catch (IllegalStateException e) {
            // Shutdown in progress: the hook runs or is already running.
        }
    }
}
