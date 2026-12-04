package com.watchtower15.spring.boot;

import com.watchtower15.WatchTower15Client;
import com.watchtower15.errors.ConfigurationException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * The API client bean when the API key is unset or malformed: every call throws a {@link
 * ConfigurationException} naming the property, so the application starts and the first use says
 * what to set.
 */
final class UnusableClient {
    private UnusableClient() {}

    static WatchTower15Client of(String reason) {
        return (WatchTower15Client) proxy(WatchTower15Client.class, reason);
    }

    private static Object proxy(Class<?> type, String reason) {
        return Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, new Refusing(reason));
    }

    /**
     * Answers the object methods, hands out the same refusal for every area, and throws on a call.
     */
    private static final class Refusing implements InvocationHandler {
        private final String reason;

        Refusing(String reason) {
            this.reason = reason;
        }

        @Override
        @SuppressWarnings("ReferenceEquality")
        public @Nullable Object invoke(
                Object self, Method method, @Nullable Object @Nullable [] args) {
            String name = method.getName();
            if (name.equals("close")) {
                return null;
            }
            if (name.equals("toString")) {
                return "WatchTower15Client{unusable: " + reason + "}";
            }
            if (name.equals("hashCode")) {
                return System.identityHashCode(self);
            }
            if (name.equals("equals")) {
                return args != null && args.length == 1 && self == args[0];
            }
            Class<?> returned = method.getReturnType();
            if (returned.isInterface() && returned != Optional.class && returned != List.class) {
                return proxy(returned, reason);
            }
            throw new ConfigurationException(reason);
        }
    }
}
