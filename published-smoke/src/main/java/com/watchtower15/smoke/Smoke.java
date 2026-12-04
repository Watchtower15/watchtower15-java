package com.watchtower15.smoke;

import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.RawResponse;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.api.models.MeView;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.internal.generated.OperationTable;
import com.watchtower15.internal.OperationSpec;
import java.lang.module.Configuration;
import java.lang.module.ModuleFinder;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;

/** The published smoke: what a customer's build sees of the published artifacts (offline checks, then a read-only walk when a key is given). */
public final class Smoke {
    private Smoke() {}

    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class App {
        @org.springframework.context.annotation.Bean
        io.micrometer.core.instrument.MeterRegistry meterRegistry() {
            return new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        }
    }

    public static void main(String[] args) throws Exception {
        List<String> failures = new ArrayList<>();
        check("a client builds", failures, () -> {
            try (WatchTower15Client c = WatchTower15Client.fromEnv(Map.of())) {
                if (c.ingest() == null) {
                    throw new IllegalStateException("no ingest services");
                }
            }
        });
        check("every service of OperationTable is reachable", failures, Smoke::services);
        check("a call without a key names WT15_API_KEY", failures, () -> {
            try (WatchTower15Client c = WatchTower15Client.fromEnv(Map.of())) {
                c.me();
                throw new IllegalStateException("me() answered without a key");
            } catch (ConfigurationException e) {
                if (!String.valueOf(e.getMessage()).contains("WT15_API_KEY")) {
                    throw new IllegalStateException("the message does not name WT15_API_KEY: " + e.getMessage());
                }
            }
        });
        check("the core loads on the module path", failures, Smoke::modulePath);
        check("a Spring Boot context starts with the starter and watchtower15.fake=true", failures, Smoke::boot);
        String key = System.getenv("WT15_API_KEY");
        if (key != null && !key.isBlank()) {
            check("the read-only walk", failures, Smoke::walk);
        }
        if (!failures.isEmpty()) {
            System.out.println("smoke: " + failures.size() + " check(s) failed");
            System.exit(1);
        }
        System.out.println("smoke: all checks passed");
    }

    private interface Check {
        void run() throws Exception;
    }

    private static void check(String name, List<String> failures, Check c) {
        try {
            c.run();
            System.out.println("ok   " + name);
        } catch (Throwable t) {
            failures.add(name);
            System.out.println("FAIL " + name + ": " + t);
        }
    }

    private static void services() throws Exception {
        int n = 0;
        for (OperationSpec s : OperationTable.ALL) {
            if (s.id().equals("public.me.view")) {
                n++;
                continue;
            }
            Method accessor = WatchTower15Client.class.getMethod(s.accessor());
            boolean found = false;
            for (Method m : accessor.getReturnType().getMethods()) {
                found |= m.getName().equals(s.methodName());
            }
            if (!found) {
                throw new IllegalStateException(s.id() + ": " + accessor.getReturnType().getSimpleName() + " has no " + s.methodName());
            }
            n++;
        }
        if (n < 100) {
            throw new IllegalStateException("only " + n + " operations");
        }
        System.out.println("     " + n + " operations reachable");
    }

    private static void modulePath() throws Exception {
        List<Path> jars = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(java.io.File.pathSeparator)) {
            String f = Path.of(entry).getFileName().toString();
            if (f.startsWith("watchtower15-java-") || f.startsWith("jackson-core-") || f.startsWith("jspecify-")) {
                jars.add(Path.of(entry));
            }
        }
        if (jars.size() != 3) {
            throw new IllegalStateException("expected three jars, found " + jars);
        }
        ModuleFinder finder = ModuleFinder.of(jars.toArray(new Path[0]));
        Configuration cfg = ModuleLayer.boot().configuration().resolve(finder, ModuleFinder.of(), Set.of("com.watchtower15"));
        ModuleLayer layer = ModuleLayer.boot().defineModulesWithOneLoader(cfg, ClassLoader.getSystemClassLoader());
        Class<?> c = layer.findLoader("com.watchtower15").loadClass("com.watchtower15.WatchTower15Client");
        if (!c.getModule().isNamed()) {
            throw new IllegalStateException("the client is not in a named module");
        }
    }

    private static void boot() {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(App.class)
                .web(org.springframework.boot.WebApplicationType.NONE)
                .properties("watchtower15.fake=true", "spring.main.banner-mode=off")
                .run()) {
            WatchTower15Client client = ctx.getBean(WatchTower15Client.class);
            if (!(client instanceof com.watchtower15.testing.FakeClient)) {
                throw new IllegalStateException("the client bean is " + client.getClass());
            }
            ctx.getBean(com.watchtower15.metrics.Aggregator.class);
        }
    }

    private static void walk() throws Exception {
        String ir = System.getenv("WT15_SMOKE_IR");
        if (ir == null || ir.isBlank()) {
            throw new IllegalStateException("WT15_SMOKE_IR is not set");
        }
        JsonObject doc = JsonValue.parse(Files.readString(Path.of(ir))).asObject();
        Map<String, OperationSpec> specs = new java.util.LinkedHashMap<>();
        for (OperationSpec s : OperationTable.ALL) {
            specs.put(s.id(), s);
        }
        try (WatchTower15Client c = WatchTower15Client.fromEnv()) {
            RawResponse<MeView> me = c.meWithRawResponse(null);
            System.out.println("     me() -> " + me.statusCode());
            int lists = 0;
            for (JsonValue item : doc.get("operations").asArray().items()) {
                JsonObject op = item.asObject();
                if (!"v1".equals(op.get("document").asString()) || !"GET".equals(op.get("method").asString())
                        || !op.get("paged").asBoolean() || !op.get("path_params").asArray().items().isEmpty()) {
                    continue;
                }
                boolean required = false;
                for (JsonValue q : op.get("query_params").asArray().items()) {
                    required |= q.asObject().get("required").asBoolean();
                }
                if (required) {
                    continue;
                }
                OperationSpec s = specs.get(op.get("id").asString());
                if (s == null) {
                    throw new IllegalStateException(op.get("id").asString() + " is not in the OperationTable");
                }
                Object page = list(c, s);
                lists++;
                if (s.id().equals("public.servers.list")) {
                    int items = 0;
                    for (Object ignored : ((com.watchtower15.api.Page<?>) page).autoPager()) {
                        if (++items == 3) {
                            break;
                        }
                    }
                    System.out.println("     servers pager items: " + items);
                }
            }
            System.out.println("     " + lists + " lists at limit 1");
            JsonObject env = c.request("GET", "/me");
            System.out.println("     request(GET /me) -> " + (env.has("data") ? "data" : "no data"));
        }
    }

    private static Object list(WatchTower15Client c, OperationSpec s) throws Exception {
        Method accessor = WatchTower15Client.class.getMethod(s.accessor());
        Object service = accessor.invoke(c);
        for (Method m : accessor.getReturnType().getMethods()) {
            if (m.getName().equals(s.methodName()) && m.getParameterCount() == 1
                    && !m.getParameterTypes()[0].getSimpleName().equals("RequestOptions")) {
                Class<?> pt = m.getParameterTypes()[0];
                Object builder = pt.getMethod("builder").invoke(null);
                for (Method setter : builder.getClass().getMethods()) {
                    if (setter.getName().equals("limit") && setter.getParameterCount() == 1) {
                        setter.invoke(builder, 1L);
                    }
                }
                return m.invoke(service, builder.getClass().getMethod("build").invoke(builder));
            }
        }
        for (Method m : accessor.getReturnType().getMethods()) {
            if (m.getName().equals(s.methodName()) && m.getParameterCount() == 0) {
                return m.invoke(service);
            }
        }
        throw new IllegalStateException(s.id() + ": no list method to call");
    }
}
