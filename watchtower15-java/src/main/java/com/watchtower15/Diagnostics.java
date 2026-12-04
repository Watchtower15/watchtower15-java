package com.watchtower15;

import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.errors.ApiException;
import com.watchtower15.errors.ConfigurationException;
import com.watchtower15.errors.UnexpectedResponseException;
import com.watchtower15.http.HttpTransport;
import com.watchtower15.http.JdkHttpTransport;
import com.watchtower15.http.TransportOptions;
import com.watchtower15.http.TransportRequest;
import com.watchtower15.http.TransportResponse;
import com.watchtower15.internal.Urls;
import com.watchtower15.internal.UserAgent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The checks PHP's <code>watchtower15 test</code> makes, as a report, since a Java application has
 * no <code>vendor/bin</code>: <code>check</code> asks the API with the client's own key, <code>
 * reachability</code> asks the two hosts with no credential at all. Neither writes.
 */
public final class Diagnostics {
    private Diagnostics() {}

    /** What a check found. */
    public enum Status {
        /** WatchTower15 answered as it should. */
        OK,
        /** No answer came. */
        NOT_REACHED,
        /** An edge or proxy answered, not WatchTower15. */
        PROXY,
        /** WatchTower15 refused the call. */
        REFUSED,
        /** The client has no credential for the check. */
        NOT_CONFIGURED,
        /** The check failed for another reason. */
        FAILED
    }

    /** One check. */
    public static final class Check {
        private final String name;
        private final String label;
        private final Status status;
        private final String text;

        Check(String name, String label, Status status, String text) {
            this.name = name;
            this.label = label;
            this.status = status;
            this.text = text;
        }

        /**
         * The check's short name: <code>api_key</code>, <code>api</code> or <code>ingest</code>.
         */
        public String name() {
            return name;
        }

        /** The check's label. */
        public String label() {
            return label;
        }

        /** What it found. */
        public Status status() {
            return status;
        }

        /** The facts, never a credential. */
        public String text() {
            return text;
        }

        @Override
        public String toString() {
            return label + ": " + text;
        }
    }

    /** The checks of one run. */
    public static final class Report {
        private final List<Check> checks;

        Report(List<Check> checks) {
            this.checks = Collections.unmodifiableList(new ArrayList<>(checks));
        }

        /** The checks, in order. */
        public List<Check> checks() {
            return checks;
        }

        /** Whether every check is OK. */
        public boolean ok() {
            return checks.stream().allMatch(c -> c.status == Status.OK);
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder();
            for (Check c : checks) {
                out.append(c).append('\n');
            }
            return out.toString();
        }
    }

    /** Asks the API who the client's key is: <code>me()</code>, and what it can do. */
    public static Report check(WatchTower15Client client) {
        try {
            var me = client.me();
            var key = me.key();
            return one(
                    new Check(
                            "api_key",
                            "API key",
                            Status.OK,
                            "key \""
                                    + key.name()
                                    + "\", scopes ["
                                    + String.join(", ", key.scopes())
                                    + "], organisation \""
                                    + me.organisation().name()
                                    + "\", expires "
                                    + key.expiresAt()));
        } catch (ConfigurationException e) {
            return one(
                    new Check(
                            "api_key",
                            "API key",
                            Status.NOT_CONFIGURED,
                            "no API key is configured: " + e.getMessage()));
        } catch (ApiConnectionException e) {
            return one(
                    new Check(
                            "api_key",
                            "API key",
                            Status.NOT_REACHED,
                            "not reached (" + reason(e) + "): " + e.getMessage()));
        } catch (UnexpectedResponseException e) {
            return one(
                    new Check(
                            "api_key",
                            "API key",
                            Status.PROXY,
                            "an edge or proxy answered ("
                                    + status(e)
                                    + e.cfRay().map(r -> ", CF-Ray " + r).orElse("")
                                    + ")"));
        } catch (ApiException e) {
            return one(
                    new Check(
                            "api_key",
                            "API key",
                            Status.REFUSED,
                            "refused by WatchTower15 ("
                                    + status(e)
                                    + ")"
                                    + e.errorCode().map(c -> " " + c).orElse("")
                                    + e.requestId().map(r -> ", request " + r).orElse("")));
        } catch (RuntimeException e) {
            return one(
                    new Check(
                            "api_key",
                            "API key",
                            Status.FAILED,
                            "failed: " + e.getClass().getSimpleName()));
        }
    }

    /** Asks the two hosts with no credential, over the JDK transport. */
    public static Report reachability(String apiUrl, String ingestUrl) {
        return reachability(apiUrl, ingestUrl, new JdkHttpTransport());
    }

    /** Asks the two hosts with no credential, over the given transport. */
    public static Report reachability(String apiUrl, String ingestUrl, HttpTransport transport) {
        String api = Urls.base(apiUrl, "apiUrl");
        String ingest = Urls.base(ingestUrl, "ingestUrl");
        List<Check> checks = new ArrayList<>();
        checks.add(probe(transport, "api", "API", api + "/me"));
        checks.add(probe(transport, "ingest", "Ingest", ingest + "/api/metric-sources/ingest"));
        return new Report(checks);
    }

    private static Check probe(HttpTransport transport, String name, String label, String url) {
        String host = java.net.URI.create(url).getHost();
        TransportRequest request =
                new TransportRequest(
                        "GET",
                        url,
                        Map.of(
                                "User-Agent", List.of(UserAgent.build(null, null)),
                                "Accept", List.of("application/json")),
                        null);
        try {
            TransportResponse response =
                    transport.execute(
                            request,
                            new TransportOptions(Duration.ofSeconds(30), Duration.ofSeconds(2)));
            int status = response.status();
            boolean json = response.bodyText().stripLeading().startsWith("{");
            if ((status == 401 || status == 403) && json) {
                return new Check(
                        name,
                        label,
                        Status.OK,
                        "reached WatchTower15 (" + host + ", HTTP " + status + ")");
            }
            String ray = response.header("cf-ray").map(r -> ", CF-Ray " + r).orElse("");
            return new Check(
                    name,
                    label,
                    Status.PROXY,
                    "an edge or proxy answered ("
                            + host
                            + ", HTTP "
                            + status
                            + ", "
                            + response.header("content-type").orElse("no content type")
                            + ray
                            + ")");
        } catch (ApiConnectionException e) {
            return new Check(
                    name, label, Status.NOT_REACHED, "not reached (" + reason(e) + "): " + host);
        }
    }

    private static String reason(ApiConnectionException e) {
        if (e.isTimeout()) {
            return "timeout";
        }
        return e.wasSent() ? "connection lost" : "connect failed";
    }

    private static String status(ApiException e) {
        return e.statusCode().isPresent() ? String.valueOf(e.statusCode().getAsInt()) : "?";
    }

    private static Report one(Check check) {
        return new Report(List.of(check));
    }
}
