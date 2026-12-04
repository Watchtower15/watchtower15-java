package com.watchtower15.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.watchtower15.JsonArray;
import com.watchtower15.JsonObject;
import com.watchtower15.JsonValue;
import com.watchtower15.RawResponse;
import com.watchtower15.RequestOptions;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.api.AsyncPage;
import com.watchtower15.api.Page;
import com.watchtower15.api.models.DomainsListItem;
import com.watchtower15.api.models.DomainsRunScan;
import com.watchtower15.api.models.MeView;
import com.watchtower15.api.models.MetricType;
import com.watchtower15.api.models.ScanType;
import com.watchtower15.api.models.ScansView;
import com.watchtower15.api.models.TagGroupsCreate;
import com.watchtower15.api.models.TagsCreate;
import com.watchtower15.api.params.DomainsListParams;
import com.watchtower15.api.params.LogsSearchParams;
import com.watchtower15.api.params.ServersListParams;
import com.watchtower15.api.params.TagGroupsCreateParams;
import com.watchtower15.api.params.TagGroupsUpdateParams;
import com.watchtower15.api.params.TagsCreateParams;
import com.watchtower15.api.params.TagsListParams;
import com.watchtower15.api.params.TagsUpdateParams;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.InvalidRequestException;
import com.watchtower15.errors.NotFoundException;
import com.watchtower15.errors.PermissionException;
import com.watchtower15.errors.RateLimitException;
import com.watchtower15.ingest.IngestResult;
import com.watchtower15.ingest.LogLine;
import com.watchtower15.ingest.MetricPoint;
import com.watchtower15.ingest.MetricSourceListing;
import com.watchtower15.internal.OperationSpec;
import com.watchtower15.internal.generated.OperationTable;
import com.watchtower15.metrics.Aggregator;
import com.watchtower15.metrics.FlushReport;
import com.watchtower15.micrometer.MeterSelection;
import com.watchtower15.micrometer.WatchTower15MeterRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The live suite V1 to V12 and V15 (Plan WT15-SDK-00017 §3.7): the Java SDK against the stack. */
class LiveSuiteTest {
    private static final String RUN = Live.run();

    /** PHP's LISTS map: a path parameter and the area whose first row it takes. */
    private static final Map<String, String> LISTS =
            Map.ofEntries(
                    Map.entry("server_uuid", "servers"),
                    Map.entry("domain_uuid", "domains"),
                    Map.entry("service_uuid", "services"),
                    Map.entry("incident_uuid", "incidents"),
                    Map.entry("custom_metric_uuid", "customMetrics"),
                    Map.entry("database_uuid", "databases"),
                    Map.entry("server_profile_uuid", "serverProfiles"),
                    Map.entry("metric_source_uuid", "metricSources"),
                    Map.entry("log_source_uuid", "logSources"),
                    Map.entry("tag_group_uuid", "tagGroups"));

    @Test
    void v1MeAnswersDemoOrgAndTheKeysScopes() {
        MeView me = Live.client().me();
        assertEquals(Live.env("WT15_IT_ORGANISATION_UUID"), me.organisation().uuid());
        assertFalse(me.key().scopes().isEmpty());
    }

    // ------------------------------------------------------------------ V2

    @Test
    void v2EveryGetOperationAnswersWhatTheServerSent() {
        JsonObject ir = readIr();
        WatchTower15Client c = Live.client();
        Map<String, List<String>> enums = new LinkedHashMap<>();
        for (JsonValue e : ir.get("enums").asArray().items()) {
            List<String> values = new ArrayList<>();
            for (JsonValue v : e.asObject().get("values").asArray().items()) {
                values.add(v.asObject().get("value").asString());
            }
            enums.put(e.asObject().get("name").asString(), values);
        }
        Map<String, OperationSpec> specs = new LinkedHashMap<>();
        for (OperationSpec s : OperationTable.ALL) {
            specs.put(s.id(), s);
        }
        Map<String, String> firsts = new LinkedHashMap<>();
        String domain = first(c, firsts, "domains");
        int expected = 0;
        int checked = 0;
        for (JsonValue item : ir.get("operations").asArray().items()) {
            JsonObject op = item.asObject();
            if (!"v1".equals(op.get("document").asString())
                    || !"GET".equals(op.get("method").asString())) {
                continue;
            }
            expected++;
            String id = op.get("id").asString();
            boolean zero = false;
            List<String> ids = new ArrayList<>();
            Map<String, Object> pathValues = new LinkedHashMap<>();
            for (JsonValue pv : op.get("path_params").asArray().items()) {
                JsonObject p = pv.asObject();
                String name = p.get("name").asString();
                String value = null;
                if (name.equals("scan_uuid")) {
                    if (domain != null) {
                        Object page =
                                Live.call(
                                        c,
                                        "domains",
                                        "scans",
                                        List.of(domain),
                                        Map.of("type", "dns", "limit", 1));
                        List<?> data = ((Page<?>) page).data();
                        value = data.isEmpty() ? null : Live.uuidOf(data.get(0));
                    }
                } else if (name.equals("tag_uuid")) {
                    value = firstTag(c);
                } else if (name.equals("finding_uuid")) {
                    value = firstFinding(c, first(c, firsts, "servers"));
                } else if (LISTS.containsKey(name)) {
                    value = first(c, firsts, LISTS.get(name));
                } else if ("enum".equals(p.get("type").asObject().get("kind").asString())) {
                    List<String> values =
                            enums.get(p.get("type").asObject().get("enum").asString());
                    value = values == null || values.isEmpty() ? null : values.get(0);
                }
                if (value == null) {
                    value = Live.ZERO_UUID;
                    zero = true;
                }
                ids.add(value);
                pathValues.put(name, value);
            }
            Map<String, Object> query = new LinkedHashMap<>();
            JsonValue queryParams = op.get("query_params");
            if (op.get("paged").asBoolean()) {
                for (JsonValue qv : queryParams.asArray().items()) {
                    if (qv.asObject().get("name").asString().equals("limit")) {
                        query.put("limit", 1L);
                    }
                }
            }
            for (JsonValue qv : queryParams.asArray().items()) {
                JsonObject q = qv.asObject();
                if (!q.get("required").asBoolean()) {
                    continue;
                }
                String name = q.get("name").asString();
                switch (name) {
                    case "entity_type" -> query.put("entity_type", "server");
                    case "entity_uuid" -> {
                        String server = first(c, firsts, "servers");
                        if (server == null) {
                            server = Live.ZERO_UUID;
                            zero = true;
                        }
                        query.put("entity_uuid", server);
                    }
                    case "uuid", "at" -> {
                        if (!id.equals("public.logs.context") && !id.equals("public.logs.view")) {
                            fail(id + ": the required parameter " + name + " has no rule");
                        }
                        zero = true;
                        query.put(
                                name,
                                name.equals("uuid") ? Live.ZERO_UUID : "2026-01-01T00:00:00Z");
                    }
                    default -> {
                        JsonObject type = q.get("type").asObject();
                        List<String> values =
                                "enum".equals(type.get("kind").asString())
                                        ? enums.get(type.get("enum").asString())
                                        : null;
                        if (values == null || values.isEmpty()) {
                            fail(id + ": the required parameter " + name + " has no rule");
                        } else {
                            query.put(name, values.get(0));
                        }
                    }
                }
            }
            OperationSpec spec = specs.get(id);
            assertTrue(spec != null, id + ": the OperationTable does not hold it");
            Object result = null;
            RuntimeException error = null;
            try {
                result =
                        id.equals("public.me.view")
                                ? c.me()
                                : Live.call(c, spec.accessor(), spec.methodName(), ids, query);
            } catch (RuntimeException e) {
                error = e;
            }
            if (zero) {
                Class<? extends RuntimeException> want =
                        id.equals("public.logs.context") || id.equals("public.logs.view")
                                ? InvalidRequestException.class
                                : NotFoundException.class;
                assertTrue(
                        want.isInstance(error),
                        id
                                + " with the zero uuid: want "
                                + want.getSimpleName()
                                + ", got "
                                + error);
                checked++;
                continue;
            }
            if (error != null) {
                throw new AssertionError(id + ": " + error, error);
            }
            JsonObject envelope = JsonValue.parse(Live.transport().lastBody()).asObject();
            JsonValue sent = envelope.has("data") ? envelope.get("data") : JsonValue.nullValue();
            JsonValue meta = envelope.has("meta") ? envelope.get("meta") : JsonValue.nullValue();
            // The same answer once more, through request(), to tell a stable answer from one that
            // moves between calls.
            Map<String, Object> again = new LinkedHashMap<>(pathValues);
            again.putAll(query);
            JsonObject second = c.request("GET", op.get("path").asString(), again);
            JsonValue sentAgain = second.has("data") ? second.get("data") : JsonValue.nullValue();
            boolean shapeOnly = !strip(sent).equals(strip(sentAgain));
            JsonValue decoded;
            if (result instanceof Page<?> page) {
                decoded = Live.json(page.data());
                if (!meta.isNull() && page.meta().isPresent()) {
                    String d = holds(strip(meta), strip(page.meta().get()), "meta", shapeOnly);
                    assertEquals("", d, id + " " + d);
                }
            } else if (result == null) {
                decoded = JsonValue.nullValue();
            } else {
                decoded = Live.json(result);
            }
            String d = holds(strip(sent), strip(decoded), "", shapeOnly);
            assertEquals("", d, id + " " + d + " (shape only: " + shapeOnly + ")");
            checked++;
        }
        assertEquals(expected, checked, "every GET counted");
        assertTrue(expected >= 50, "the IR's v1 holds " + expected + " GET operations");
    }

    private static JsonObject readIr() {
        String file = System.getenv("WT15_IT_IR");
        if (file == null || file.isBlank()) {
            return fail(
                    "WT15_IT_IR is not set: V2 reads the IR from the file the recipe names there");
        }
        try {
            return JsonValue.parse(Files.readString(Path.of(file))).asObject();
        } catch (java.io.IOException | RuntimeException e) {
            return fail("WT15_IT_IR (" + file + ") cannot be read: " + e);
        }
    }

    private static String first(WatchTower15Client c, Map<String, String> cache, String area) {
        if (!cache.containsKey(area)) {
            cache.put(area, Live.firstUuid(c, area, Map.of("limit", 1L)));
        }
        return cache.get(area);
    }

    private static String firstTag(WatchTower15Client c) {
        for (var group : c.tags().list(TagsListParams.builder().limit(100L).build()).data()) {
            if (!group.tags().isEmpty()) {
                return group.tags().get(0).uuid();
            }
        }
        return null;
    }

    private static String firstFinding(WatchTower15Client c, String server) {
        if (server == null) {
            return null;
        }
        Object page =
                Live.call(c, "servers", "securityFindings", List.of(server), Map.of("limit", 1L));
        List<?> data = ((Page<?>) page).data();
        return data.isEmpty() ? null : Live.uuidOf(data.get(0));
    }

    private static JsonValue strip(JsonValue v) {
        if (v.isObject()) {
            Map<String, JsonValue> out = new LinkedHashMap<>();
            v.asObject()
                    .members()
                    .forEach((k, e) -> {
                        if (!k.equals("window")) {
                            out.put(k, strip(e));
                        }
                    });
            return JsonObject.of(out);
        }
        if (v.isArray()) {
            List<JsonValue> out = new ArrayList<>();
            for (JsonValue e : v.asArray().items()) {
                out.add(strip(e));
            }
            return JsonArray.of(out);
        }
        return v;
    }

    /**
     * Where the decoded value first differs from the envelope's, "" when every key and value is
     * held.
     */
    private static String holds(JsonValue env, JsonValue got, String path, boolean shapeOnly) {
        if (env.isNull()) {
            return "";
        }
        if (env.isObject()) {
            if (!got.isObject()) {
                return path + ": the envelope has an object, decoded " + got.kind();
            }
            for (String k : new java.util.TreeSet<>(env.asObject().names())) {
                JsonValue e = env.asObject().get(k);
                if (!got.asObject().has(k)) {
                    if (e.isNull()) {
                        continue;
                    }
                    return path + "/" + k + ": missing in decoded";
                }
                String d = holds(e, got.asObject().get(k), path + "/" + k, shapeOnly);
                if (!d.isEmpty()) {
                    return d;
                }
            }
            return "";
        }
        if (env.isArray()) {
            if (!got.isArray()) {
                return path + ": the envelope has an array, decoded " + got.kind();
            }
            List<JsonValue> e = env.asArray().items();
            List<JsonValue> g = got.asArray().items();
            if (e.size() != g.size()) {
                return path + ": " + e.size() + " rows in the envelope, " + g.size() + " decoded";
            }
            for (int i = 0; i < e.size(); i++) {
                String d = holds(e.get(i), g.get(i), path + "[" + i + "]", shapeOnly);
                if (!d.isEmpty()) {
                    return d;
                }
            }
            return "";
        }
        if (env.isString()) {
            if (!got.isString()) {
                return path + ": envelope \"" + env.asString() + "\", decoded " + got.kind();
            }
            if (shapeOnly || got.asString().equals(env.asString())) {
                return "";
            }
            try {
                if (java.time.Instant.parse(env.asString())
                        .equals(java.time.Instant.parse(got.asString()))) {
                    return "";
                }
            } catch (java.time.format.DateTimeParseException ignored) {
                // Not instants: they differ.
            }
            return path
                    + ": envelope \""
                    + env.asString()
                    + "\", decoded \""
                    + got.asString()
                    + "\"";
        }
        if (env.isNumber()) {
            if (!got.isNumber()) {
                return path + ": envelope " + env.asNumberText() + ", decoded " + got.kind();
            }
            if (shapeOnly || env.asDouble() == got.asDouble()) {
                return "";
            }
            return path + ": envelope " + env.asNumberText() + ", decoded " + got.asNumberText();
        }
        if (env.isBoolean()) {
            if (!got.isBoolean()) {
                return path + ": envelope " + env.asBoolean() + ", decoded " + got.kind();
            }
            if (shapeOnly || env.asBoolean() == got.asBoolean()) {
                return "";
            }
            return path + ": envelope " + env.asBoolean() + ", decoded " + got.asBoolean();
        }
        return "";
    }

    // ------------------------------------------------------------------ V3, V4

    private static List<String> serverUuids(WatchTower15Client c, boolean paging) {
        List<String> out = new ArrayList<>();
        if (paging) {
            for (var s :
                    c.servers().list(ServersListParams.builder().limit(2L).build()).autoPager()) {
                out.add(s.uuid());
                if (out.size() == 5) {
                    break;
                }
            }
            return out;
        }
        for (var s : c.servers().list(ServersListParams.builder().limit(5L).build()).data()) {
            out.add(s.uuid());
        }
        return out;
    }

    private static List<String> serverUuidsAsync(WatchTower15Client c) {
        List<String> out = new ArrayList<>();
        AsyncPage<?> page =
                c.async().servers().list(ServersListParams.builder().limit(2L).build()).join();
        List<String> all = new ArrayList<>();
        page.autoPager()
                .forEach(s -> {
                    Object o = s;
                    all.add(Live.uuidOf(o));
                })
                .join();
        for (String id : all) {
            out.add(id);
            if (out.size() == 5) {
                break;
            }
        }
        return out;
    }

    @Test
    void v3IteratingReadsTheSameFirstFiveServersAsOnePageOfFive() {
        WatchTower15Client c = Live.client();
        List<String> paged = serverUuids(c, true);
        List<String> one = serverUuids(c, false);
        assertFalse(paged.isEmpty());
        assertTrue(one.size() >= paged.size(), one.toString());
        assertEquals(one.subList(0, paged.size()), paged);
        assertEquals(paged, serverUuidsAsync(c));
    }

    @Test
    void v4TheApisRefusalsAreTheTypedErrors() {
        WatchTower15Client c = Live.client();
        WatchTower15Client narrow = Live.clientWithKey(Live.env("WT15_IT_NARROW_API_KEY"));
        assertThrows(
                PermissionException.class,
                () -> narrow.domains().list(DomainsListParams.builder().build()));
        assertThrows(
                InvalidRequestException.class,
                () -> c.servers().list(ServersListParams.builder().page(0L).build()));
        assertThrows(
                NotFoundException.class,
                () -> c.servers().view("1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed"));
    }

    // ------------------------------------------------------------------ V5, V6, V7

    private static RequestOptions key(String key) {
        return RequestOptions.builder().idempotencyKey(key).build();
    }

    @Test
    void v5ATagGroupAndATagAreCreatedKeyedRepeatedUpdatedAndDeleted() {
        WatchTower15Client c = Live.client();
        String name = "sdk-it-java-" + RUN;
        TagGroupsCreate group =
                c.tagGroups()
                        .create(
                                TagGroupsCreateParams.builder().name(name).build(),
                                key(name + "-group"));
        TagsCreateParams tagParams =
                TagsCreateParams.builder().name(name).tagGroupUuid(group.uuid()).build();
        TagsCreate tag = c.tags().create(tagParams, key(name + "-tag"));
        RawResponse<TagsCreate> again =
                c.tags().withRawResponse().create(tagParams, key(name + "-tag"));
        assertTrue(again.info().replayed(), "the repeated create is a replay");
        assertEquals(tag.uuid(), again.parse().uuid());
        c.tags().update(tag.uuid(), TagsUpdateParams.builder().name(name + "-b").build(), null);
        c.tagGroups()
                .update(
                        group.uuid(),
                        TagGroupsUpdateParams.builder().name(name + "-b").build(),
                        null);
        c.tags().delete(tag.uuid());
        c.tagGroups().delete(group.uuid());
    }

    @Test
    void v6ASslScanIsKeyedRepeatedRefusedWithAFreshKeyAndWaitedFor() {
        WatchTower15Client c = Live.client();
        List<DomainsListItem> domains = new ArrayList<>();
        for (DomainsListItem d :
                c.domains().list(DomainsListParams.builder().build()).autoPager()) {
            domains.add(d);
        }
        java.util.Collections.reverse(domains);
        DomainsRunScan scan = null;
        String uuid = null;
        int cooling = 0;
        ScanType ssl = ScanType.of("ssl");
        for (DomainsListItem d : domains) {
            if (!d.active()) {
                continue;
            }
            String id = Live.uuidOf(d);
            try {
                scan = c.domains().runScan(id, ssl, once(RUN + "-" + id));
                uuid = id;
                break;
            } catch (RateLimitException e) {
                cooling++;
            }
        }
        assertTrue(
                scan != null,
                "every domain is cooling from an earlier run ("
                        + cooling
                        + "): wait ten minutes or re-seed");
        RawResponse<DomainsRunScan> again =
                c.domains().withRawResponse().runScan(uuid, ssl, once(RUN + "-" + uuid));
        assertTrue(again.info().replayed(), "the repeat with the key is a replay");
        assertEquals(scan.scanUuid(), again.parse().scanUuid());
        final String domain = uuid;
        RateLimitException refused =
                assertThrows(
                        RateLimitException.class,
                        () ->
                                c.domains()
                                        .runScan(domain, ssl, once(RUN + "-" + domain + "-fresh")));
        long seconds = refused.retryAfter().orElseThrow().toSeconds();
        assertTrue(seconds >= 1 && seconds <= 600, "retryAfter " + seconds);
        ScansView done = c.scans().waitUntilFinished(scan.scanUuid(), Duration.ofMinutes(3));
        assertFalse(
                done.status().equals("queued") || done.status().equals("running"), done.status());
    }

    private static RequestOptions once(String suffix) {
        return RequestOptions.builder()
                .idempotencyKey("sdk-it-java-" + suffix)
                .maxRetries(0)
                .build();
    }

    @Test
    void v7RequestAnswersWhatTheGeneratedMethodDoes() {
        WatchTower15Client c = Live.client();
        String server = Live.firstUuid(c, "servers", Map.of("limit", 1L));
        assertTrue(server != null, "the stack has no server");
        JsonObject envelope =
                c.request("GET", "/servers/{server_uuid}/ports", Map.of("server_uuid", server));
        Object generated = c.servers().ports(server);
        JsonValue decoded =
                generated instanceof Page<?> p ? Live.json(p.data()) : Live.json(generated);
        assertEquals("", holds(envelope.get("data"), decoded, "", false));
        JsonObject me = c.request("GET", "/me");
        assertEquals("", holds(me.get("data"), Live.json(c.me()), "", false));
    }

    // ------------------------------------------------------------------ V8, V9, V10

    private static void checkSkipped(IngestResult r, int sent, boolean withBatch) {
        assertFalse(r.accepted(), r.toString());
        assertEquals(0L, r.count(), r.toString());
        assertEquals(sent, r.sent(), r.toString());
        assertEquals((long) sent, r.rejected().getOrDefault("metric_awaiting_approval", 0L));
        assertEquals((long) sent, r.rejectedTotal());
        if (withBatch) {
            assertFalse(r.batchIds().isEmpty(), "the first push has batch ids");
        }
    }

    private static Map<String, String> listed(WatchTower15Client c) {
        MetricSourceListing listing = c.ingest().metrics().list();
        Map<String, String> out = new LinkedHashMap<>();
        listing.metrics().forEach(m -> out.put(m.key(), m.status()));
        return out;
    }

    private static MetricPoint point(String metric, String type, double value) {
        return MetricPoint.builder()
                .metric(metric)
                .metricType(MetricType.of(type))
                .value(value)
                .build();
    }

    @Test
    void v8MetricsArePushedTwiceWithOneKeyAndListed() {
        WatchTower15Client c = Live.client();
        String key = "sdk-it-java-metrics-" + RUN;
        List<MetricPoint> points =
                List.of(
                        point("sdk.it.java.push", "count", 3),
                        point("sdk.it.java.level", "level", 812));
        IngestResult first = Live.busy("V8", () -> c.ingest().metrics().push(points, key));
        IngestResult second = c.ingest().metrics().push(points, key);
        checkSkipped(first, 2, true);
        checkSkipped(second, 2, false);
        Map<String, String> listed = listed(c);
        for (String name : List.of("sdk.it.java.push", "sdk.it.java.level")) {
            assertFalse(listed.getOrDefault(name, "").isEmpty(), name + " in " + listed);
        }
    }

    static List<String> searchLogs(WatchTower15Client c, String search) {
        Page<com.watchtower15.api.models.LogsSearchItem> page =
                c.logs()
                        .search(
                                LogsSearchParams.builder()
                                        .sourceUuids(List.of(Live.env("WT15_IT_LOG_SOURCE_UUID")))
                                        .streams(List.of(Live.STREAM))
                                        .search(search)
                                        .period("1h")
                                        .build());
        List<String> out = new ArrayList<>();
        page.data()
                .forEach(m ->
                        out.add(
                                m.message()
                                        + " ["
                                        + m.level().orElse("")
                                        + "/"
                                        + m.stream().orElse("")
                                        + "]"));
        return out;
    }

    static long count(List<String> messages, String word) {
        return messages.stream().filter(m -> m.contains(word)).count();
    }

    @Test
    void v9LogsArePushedUnderOneKeyTwiceAndFoundOnceEach() {
        WatchTower15Client c = Live.client();
        String key = "sdk-it-java-logs-" + RUN;
        List<LogLine> lines =
                List.of(
                        LogLine.builder()
                                .message("sdk-it-java " + RUN + " first")
                                .logLevel("info")
                                .streamName(Live.STREAM)
                                .build(),
                        LogLine.builder()
                                .message("sdk-it-java " + RUN + " second")
                                .logLevel("info")
                                .streamName(Live.STREAM)
                                .build());
        IngestResult first = c.ingest().logs().push(lines, key);
        IngestResult second = c.ingest().logs().push(lines, key);
        assertTrue(first.accepted() && first.count() == 2, first.toString());
        assertEquals(first.batchIds(), second.batchIds());
        List<String> found =
                Live.until(
                        () -> searchLogs(c, RUN + " first"),
                        m ->
                                count(m, "first") > 0
                                        && count(searchLogs(c, RUN + " second"), "second") > 0);
        found = new ArrayList<>(found);
        found.addAll(searchLogs(c, RUN + " second"));
        assertEquals(1, count(found, "first"), found.toString());
        assertEquals(1, count(found, "second"), found.toString());
        assertTrue(
                found.stream().anyMatch(m -> m.endsWith("[info/" + Live.STREAM + "]")),
                found.toString());
    }

    @Test
    void v10AnIngestTokenInTheApiKeySlotIsRefusedBeforeAnyRequest() {
        assertThrows(
                ConfigurationException.class,
                () ->
                        WatchTower15Client.builder()
                                .apiKey(Live.env("WT15_METRICS_TOKEN"))
                                .transport(
                                        new com.watchtower15.http.HttpTransport() {
                                            @Override
                                            public com.watchtower15.http.TransportResponse execute(
                                                    com.watchtower15.http.TransportRequest request,
                                                    com.watchtower15.http.TransportOptions
                                                            options) {
                                                throw new AssertionError("a request was sent");
                                            }

                                            @Override
                                            public java.util.concurrent.CompletableFuture<
                                                            com.watchtower15.http.TransportResponse>
                                                    executeAsync(
                                                            com.watchtower15.http.TransportRequest
                                                                    request,
                                                            com.watchtower15.http.TransportOptions
                                                                    options) {
                                                throw new AssertionError("a request was sent");
                                            }
                                        })
                                .build());
    }

    // ------------------------------------------------------------------ V11, V12

    static void checkFinal(FlushReport report) {
        assertEquals("flushed", report.status(), report.toString());
        assertTrue(report.bucketsSent() >= 1, report.toString());
        assertTrue(report.stopReason().isEmpty(), report.toString());
        for (Map.Entry<String, Long> e : report.rejected().entrySet()) {
            assertTrue(
                    e.getValue() == 0 || e.getKey().equals("metric_awaiting_approval"),
                    "rejected for another reason: " + report.rejected());
        }
    }

    @Test
    void v11AnAggregatorOnTheMetricsTokenFlushesAFinalReportAndTheMetricIsListed() {
        WatchTower15Client c = Live.client();
        Live.busy(
                "V11",
                () ->
                        c.ingest()
                                .metrics()
                                .push(
                                        List.of(
                                                point("sdk.it.java.agg", "count", 1),
                                                point("sdk.it.java.heartbeat", "count", 1)),
                                        "sdk-it-java-register-" + RUN));
        Aggregator aggregator =
                Aggregator.builder(c).heartbeat("sdk.it.java.heartbeat").manualFlush(true).build();
        aggregator.increment("sdk.it.java.agg", 2);
        FlushReport report = aggregator.close(Duration.ofSeconds(10));
        checkFinal(report);
        assertFalse(listed(c).getOrDefault("sdk.it.java.agg", "").isEmpty());
    }

    @Test
    void v12AMeterRegistryExportsTheSelectedCounterAndTheKeyIsListed() {
        WatchTower15Client c = Live.client();
        Live.busy(
                "V12",
                () ->
                        c.ingest()
                                .metrics()
                                .push(
                                        List.of(point("sdk.it.java.registry", "count", 1)),
                                        "sdk-it-java-registry-" + RUN));
        WatchTower15MeterRegistry registry =
                WatchTower15MeterRegistry.builder(c)
                        .meter(MeterSelection.named("sdk.it.java.registry"))
                        .build();
        registry.counter("sdk.it.java.registry").increment();
        registry.close();
        checkFinal(registry.lastFlushReport().orElseThrow());
        assertFalse(listed(c).getOrDefault("sdk.it.java.registry", "").isEmpty());
    }

    // ------------------------------------------------------------------ V15

    @Test
    void v15TheUserAgentNamesWatchtower15Java() {
        WatchTower15Client c = Live.client();
        c.me();
        List<String> agent = Live.transport().lastHeaders().get("User-Agent");
        assertTrue(
                agent != null && agent.get(0).startsWith("watchtower15-java/"),
                String.valueOf(agent));
    }
}
