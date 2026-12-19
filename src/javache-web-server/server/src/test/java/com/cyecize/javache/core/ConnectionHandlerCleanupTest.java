package com.cyecize.javache.core;

import com.cyecize.javache.api.RequestDestroyHandler;
import com.cyecize.javache.api.RequestHandler;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.services.LoggingService;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ConnectionHandlerCleanupTest {

    private static final LoggingService NOOP_LOG = new LoggingService() {
        @Override public void info(Object m, Object... p) {}
        @Override public void warning(Object m, Object... p) {}
        @Override public void error(Object m, Object... p) {}
        @Override public void printStackTrace(Throwable t) {}
    };

    @Test
    void socketAndAllDestroyHandlersAlwaysExecuteEvenWhenRequestHandlerThrows() {
        AtomicBoolean socketClosed = new AtomicBoolean(false);
        Socket fakeSocket = new Socket() {
            @Override public InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
            @Override public OutputStream getOutputStream() { return new ByteArrayOutputStream(); }
            @Override public boolean isClosed() { return socketClosed.get(); }
            @Override public synchronized void close() { socketClosed.set(true); }
        };

        RequestHandler explodingHandler = new RequestHandler() {
            @Override public void init() {}
            @Override
            public boolean handleRequest(InputStream is, OutputStream os, RequestHandlerSharedData sd) {
                throw new RuntimeException("simulated handler crash");
            }
            @Override public int order() { return 0; }
        };

        AtomicInteger destroyCount = new AtomicInteger(0);
        RequestDestroyHandler failingDestroy = sd -> {
            destroyCount.incrementAndGet();
            throw new RuntimeException("destroy 1 failed");
        };
        RequestDestroyHandler secondDestroy = sd -> destroyCount.incrementAndGet();

        ConnectionHandlerImpl handler = new ConnectionHandlerImpl(
                fakeSocket,
                List.of(explodingHandler),
                List.of(failingDestroy, secondDestroy),
                NOOP_LOG
        );

        handler.run();

        assertEquals(2, destroyCount.get(), "All RequestDestroyHandlers must run even after handler/destroy exceptions");
        assertTrue(socketClosed.get(), "Client socket must ALWAYS be closed in finally");
    }
}
