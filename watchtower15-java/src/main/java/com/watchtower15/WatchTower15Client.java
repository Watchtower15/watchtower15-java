package com.watchtower15;

import com.watchtower15.api.WatchTower15Services;
import com.watchtower15.api.models.MeView;

/** The client of the WatchTower15 REST API. */
public interface WatchTower15Client extends WatchTower15Services, AutoCloseable {
    /** A new builder. */
    static Builder builder() {
        throw new UnsupportedOperationException();
    }

    /** The calls of the signed-in key's own identity. */
    MeView me();

    /** The same calls, each answering with a future. */
    WatchTower15ClientAsync async();

    /** Releases what the client holds. */
    @Override
    void close();

    /** Builds a client. */
    final class Builder {
        private Builder() {}

        /** The API key. */
        public Builder apiKey(String apiKey) {
            throw new UnsupportedOperationException();
        }

        /** The API's base URL. */
        public Builder apiUrl(String apiUrl) {
            throw new UnsupportedOperationException();
        }

        /** The clock every wait goes through. */
        public Builder clock(SdkClock clock) {
            throw new UnsupportedOperationException();
        }

        /** Builds the client. */
        public WatchTower15Client build() {
            throw new UnsupportedOperationException();
        }
    }
}
