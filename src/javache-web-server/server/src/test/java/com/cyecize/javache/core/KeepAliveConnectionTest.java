package com.cyecize.javache.core;

import com.cyecize.javache.api.RequestDestroyHandler;
import com.cyecize.javache.api.RequestHandler;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.SharedDataPropertyNames;
import com.cyecize.javache.services.LoggingService;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class KeepAliveConnectionTest {

    private static final LoggingService NOOP_LOG = new LoggingService() {
        @Override public void info(Object m, Object... p) {}
        @Override public void warning(Object m, Object... p) {}
        @Override public void error(Object m, Object... p) {}
        @Override public void printStackTrace(Throwable t) {}
    };

    @Test
    void servesMultipleKeepAliveRequestsAndRunsDestroyHandlerPerRequest() {
        // 3 single-byte requests ("1", "2", "3") over one persistent socket stream, capped at maxRequests = 2
        byte[] wireInput = "123".getBytes(StandardCharsets.US_ASCII);
        ByteArrayInputStream in = new ByteArrayInputStream(wireInput);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        AtomicBoolean closed = new AtomicBoolean(false);

        Socket fakeSocket = new Socket() {
            @Override public InputStream getInputStream() { return in; }
            @Override public OutputStream getOutputStream() { return out; }
            @Override public boolean isClosed() { return closed.get(); }
            @Override public synchronized void close() { closed.set(true); }
        };

        AtomicInteger handled = new AtomicInteger(0);
        AtomicInteger destroyed = new AtomicInteger(0);

        RequestHandler handler = new RequestHandler() {
            @Override public void init() {}
            @Override
            public boolean handleRequest(InputStream is, OutputStream os, RequestHandlerSharedData sd) throws IOException {
                int b = is.read();
                if (b == -1) {
                    sd.putObject(SharedDataPropertyNames.CONNECTION_KEEP_ALIVE, Boolean.FALSE);
                    return true;
                }
                handled.incrementAndGet();
                os.write(b);
                if (!Boolean.FALSE.equals(sd.getObject(SharedDataPropertyNames.CONNECTION_KEEP_ALIVE))) {
                    sd.putObject(SharedDataPropertyNames.CONNECTION_KEEP_ALIVE, Boolean.TRUE);
                }
                return true;
            }
            @Override public int order() { return 0; }
        };

        RequestDestroyHandler destroyHandler = sd -> destroyed.incrementAndGet();

        ConnectionHandlerImpl conn = new ConnectionHandlerImpl(
                fakeSocket, List.of(handler), List.of(destroyHandler), NOOP_LOG,
                true, 5000, 2
        );
        conn.run();

        assertEquals(2, handled.get(), "Must cap persistent connection at keepAliveMaxRequests=2");
        assertEquals(2, destroyed.get(), "Destroy handler must execute once per request");
        assertEquals("12", out.toString(StandardCharsets.US_ASCII));
        assertTrue(closed.get());
    }
}
