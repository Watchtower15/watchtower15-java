package com.watchtower15.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.watchtower15.JsonValue;
import com.watchtower15.WatchTower15Client;
import com.watchtower15.api.Page;
import com.watchtower15.errors.ApiConnectionException;
import com.watchtower15.errors.NotFoundException;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** F1: the fake over the whole surface (F2, the ingest push, joins with the publishers). */
class FakeClientTest {
    private final FakeClient fake = new FakeClient();

    @Test
    void f1NothingQueuedFailsWithAnAssertionErrorNamingTheOperation() {
        AssertionError e = assertThrows(AssertionError.class, () -> fake.alarmChannels().list());
        assertTrue(e.getMessage().contains("public.alarmChannels.list"), e.getMessage());
        AssertionError r = assertThrows(AssertionError.class, () -> fake.request("GET", "/x"));
        assertTrue(r.getMessage().contains("request:GET /x"), r.getMessage());
        assertEquals(2, fake.calls().size());
    }

    @Test
    void aQueuedAnswerServesTheCallAndTheCallIsRecorded() {
        fake.queueEmpty("public.alarmChannels.delete");
        fake.alarmChannels().delete("c1");
        fake.assertCalled("public.alarmChannels.delete");
        fake.assertCalled("public.alarmChannels.delete", 1);
        fake.assertNotCalled("public.alarmChannels.list");
        FakeClient.Call call = fake.calls().get(0);
        assertEquals("DELETE", call.method());
        assertTrue(call.url().endsWith("/alarm-channels/c1"));
        assertThrows(AssertionError.class, () -> fake.assertCalled("public.alarmChannels.list"));
        assertThrows(
                AssertionError.class, () -> fake.assertNotCalled("public.alarmChannels.delete"));
        assertThrows(
                AssertionError.class, () -> fake.assertCalled("public.alarmChannels.delete", 2));
    }

    @Test
    void aMissingRequiredFieldInAnAnswerIsLeftUnsetAndAWrongTypeIsRefused() {
        fake.queue(
                "public.alarmChannels.list",
                MockTransport.page(1, 1, JsonValue.parse("{\"uuid\":\"c1\"}")));
        assertEquals("c1", fake.alarmChannels().list().data().get(0).uuid());
        fake.queue(
                "public.alarmChannels.list",
                MockTransport.page(1, 1, JsonValue.parse("{\"uuid\":1}")));
        assertThrows(
                com.watchtower15.errors.UnexpectedResponseException.class,
                () -> fake.alarmChannels().list());
    }

    @Test
    void failuresAndProblemsComeBackAsTheTypedExceptions() {
        fake.queueProblem("public.alarmChannels.delete", 404, "not_found", "gone");
        assertThrows(NotFoundException.class, () -> fake.alarmChannels().delete("c1"));
        fake.queueFailure(
                "public.alarmChannels.delete",
                new ApiConnectionException("down", null, false, false, false));
        assertThrows(ApiConnectionException.class, () -> fake.alarmChannels().delete("c1"));
    }

    @Test
    void requestPagesAndTheAsyncSurfaceAreFaked() {
        fake.queue(
                "request:GET /things/{id}",
                MockTransport.envelope(200, JsonValue.parse("{\"id\":1}")));
        assertEquals(
                1,
                fake.request("GET", "/things/{id}", Map.of("id", 1))
                        .get("data")
                        .asObject()
                        .get("id")
                        .asLong());
        fake.queue(
                "public.alarmChannels.list",
                MockTransport.page(
                        1,
                        1,
                        JsonValue.parse(
                                "{\"uuid\":\"c1\",\"name\":\"n\",\"type\":\"slack\",\"active\":true,\"signing_secret_set\":false}")));
        Page<?> page = fake.alarmChannels().list();
        assertEquals(1, page.data().size());
        fake.queueEmpty("public.alarmChannels.delete");
        fake.async().alarmChannels().delete("c9").join();
        fake.assertCalled("public.alarmChannels.delete", 1);
        WatchTower15Client asClient = fake;
        assertTrue(asClient.toString().contains("WatchTower15Client"));
    }
}
