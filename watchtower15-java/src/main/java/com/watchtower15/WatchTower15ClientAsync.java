package com.watchtower15;

import com.watchtower15.api.WatchTower15ServicesAsync;
import com.watchtower15.api.models.MeView;
import java.util.concurrent.CompletableFuture;

/** The async twin of the client: every call answers with a future. */
public interface WatchTower15ClientAsync extends WatchTower15ServicesAsync {
    /** The calls of the signed-in key's own identity. */
    CompletableFuture<MeView> me();
}
