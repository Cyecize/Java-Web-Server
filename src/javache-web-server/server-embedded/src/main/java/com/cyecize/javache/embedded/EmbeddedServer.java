package com.cyecize.javache.embedded;

import com.cyecize.ioc.services.DependencyContainer;
import com.cyecize.javache.core.ServerImpl;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lifecycle handle for an embedded Javache server instance started via
 * {@link JavacheEmbedded#startServerAsync(Integer, java.util.Map, Class)}.
 */
public class EmbeddedServer implements AutoCloseable {

    private final ServerImpl server;

    private final DependencyContainer dependencyContainer;

    private final Thread serverThread;

    private final Thread shutdownHook;

    private final AtomicBoolean stopped = new AtomicBoolean(false);

    EmbeddedServer(ServerImpl server, DependencyContainer dependencyContainer, Thread serverThread, Thread shutdownHook) {
        this.server = server;
        this.dependencyContainer = dependencyContainer;
        this.serverThread = serverThread;
        this.shutdownHook = shutdownHook;
    }

    public int getPort() {
        return this.server.getLocalPort();
    }

    public boolean isRunning() {
        return this.server.isRunning();
    }

    public DependencyContainer getDependencyContainer() {
        return this.dependencyContainer;
    }

    public void stop() {
        if (!this.stopped.compareAndSet(false, true)) {
            return;
        }
        try {
            Runtime.getRuntime().removeShutdownHook(this.shutdownHook);
        } catch (IllegalStateException | IllegalArgumentException ignored) {
        }
        this.server.stop();
        try {
            this.serverThread.join(5_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            this.dependencyContainer.close();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void close() {
        this.stop();
    }
}
