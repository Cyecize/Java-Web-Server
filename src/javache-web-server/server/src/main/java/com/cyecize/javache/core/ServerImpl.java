package com.cyecize.javache.core;

import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.javache.services.RequestHandlerLoadingService;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Core TCP server accepting client connections and dispatching each connection to a
 * Java 25 Virtual Thread, bounded by a configurable concurrency {@link Semaphore}.
 */
public class ServerImpl implements Server {

    private static final int SOCKET_TIMEOUT_MILLISECONDS = 60_000;

    private static final int ACCEPT_TIMEOUT_MILLISECONDS = 2_000;

    private static final int DEFAULT_MAX_CONCURRENT_CONNECTIONS = 512;

    private static final String LISTENING_MESSAGE_FORMAT = "http://localhost:%d";

    private final int port;

    private final LoggingService loggingService;

    private final RequestHandlerLoadingService requestHandlerLoadingService;

    private final boolean keepAliveEnabled;

    private final int keepAliveTimeoutMs;

    private final int keepAliveMaxRequests;

    private final int maxConcurrentConnections;

    private final AtomicBoolean running = new AtomicBoolean(false);

    private final CountDownLatch boundLatch = new CountDownLatch(1);

    private final Set<Socket> activeSockets = ConcurrentHashMap.newKeySet();

    private volatile ServerSocket serverSocket;

    private volatile ExecutorService virtualThreadExecutor;

    public ServerImpl(int port, LoggingService loggingService, RequestHandlerLoadingService requestHandlerLoadingService) {
        this(port, loggingService, requestHandlerLoadingService, null);
    }

    public ServerImpl(int port, LoggingService loggingService,
                      RequestHandlerLoadingService requestHandlerLoadingService,
                      JavacheConfigService configService) {
        this.port = port;
        this.loggingService = loggingService;
        this.requestHandlerLoadingService = requestHandlerLoadingService;
        this.keepAliveEnabled = getBoolConfig(configService, JavacheConfigValue.KEEP_ALIVE_ENABLED, true);
        this.keepAliveTimeoutMs = getIntConfig(configService, JavacheConfigValue.KEEP_ALIVE_TIMEOUT_MS, 15_000);
        this.keepAliveMaxRequests = getIntConfig(configService, JavacheConfigValue.KEEP_ALIVE_MAX_REQUESTS, 100);
        this.maxConcurrentConnections = Math.max(
                1,
                getIntConfig(configService, JavacheConfigValue.MAX_CONCURRENT_CONNECTIONS, DEFAULT_MAX_CONCURRENT_CONNECTIONS)
        );
    }

    /**
     * Opens the listening socket, spawns a Java 25 Virtual Thread per accepted connection
     * (bounded by {@code MAX_CONCURRENT_CONNECTIONS}), and runs until {@link #stop()} is called.
     */
    @Override
    public void run() throws IOException {
        ServerSocket socket = null;
        ExecutorService executor = null;
        try {
            socket = new ServerSocket(this.port);
            socket.setSoTimeout(ACCEPT_TIMEOUT_MILLISECONDS);
            this.serverSocket = socket;

            executor = Executors.newThreadPerTaskExecutor(
                    Thread.ofVirtual().name("javache-conn-", 0).factory()
            );
            this.virtualThreadExecutor = executor;

            final Semaphore concurrencySemaphore = new Semaphore(this.maxConcurrentConnections);
            this.running.set(true);
            this.boundLatch.countDown();

            this.loggingService.info(String.format(LISTENING_MESSAGE_FORMAT, socket.getLocalPort()));

            while (this.running.get() && !socket.isClosed()) {
                try {
                    final Socket clientSocket = socket.accept();
                    try {
                        clientSocket.setSoTimeout(SOCKET_TIMEOUT_MILLISECONDS);
                    } catch (IOException ex) {
                        this.loggingService.warning("Failed to configure accepted socket: " + ex.getMessage());
                        closeSocketQuietly(clientSocket);
                        continue;
                    }

                    try {
                        concurrencySemaphore.acquire();
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        closeSocketQuietly(clientSocket);
                        break;
                    }

                    final ConnectionHandlerImpl handler = new ConnectionHandlerImpl(
                            clientSocket,
                            this.requestHandlerLoadingService.getRequestHandlers(),
                            this.requestHandlerLoadingService.getRequestDestroyHandlers(),
                            this.loggingService,
                            this.keepAliveEnabled,
                            this.keepAliveTimeoutMs,
                            this.keepAliveMaxRequests
                    );

                    this.activeSockets.add(clientSocket);
                    try {
                        executor.execute(() -> {
                            try {
                                handler.run();
                            } finally {
                                this.activeSockets.remove(clientSocket);
                                concurrencySemaphore.release();
                            }
                        });
                    } catch (RuntimeException rejected) {
                        this.activeSockets.remove(clientSocket);
                        concurrencySemaphore.release();
                        closeSocketQuietly(clientSocket);
                    }
                } catch (SocketTimeoutException ignored) {
                } catch (IOException ex) {
                    if (!this.running.get() || socket.isClosed()) {
                        break;
                    }
                    this.loggingService.printStackTrace(ex);
                }
            }
        } finally {
            this.running.set(false);
            this.boundLatch.countDown();
            closeServerSocketQuietly(socket);
            this.closeAllActiveSockets();
            shutdownExecutor(executor);
        }
    }

    /**
     * Gracefully stops accepting new connections, closes idle/active sockets to unblock readers,
     * and drains active virtual-thread requests.
     */
    @Override
    public void stop() {
        this.running.set(false);
        closeServerSocketQuietly(this.serverSocket);
        this.closeAllActiveSockets();
        shutdownExecutor(this.virtualThreadExecutor);
    }

    private void closeAllActiveSockets() {
        for (Socket clientSocket : this.activeSockets) {
            closeSocketQuietly(clientSocket);
        }
        this.activeSockets.clear();
    }

    @Override
    public boolean isRunning() {
        return this.running.get();
    }

    @Override
    public int getLocalPort() {
        final ServerSocket socket = this.serverSocket;
        return socket != null ? socket.getLocalPort() : this.port;
    }

    /**
     * Blocks until the server socket has bound to its local port (useful for async embedded startup).
     */
    public boolean awaitBound(long timeout, TimeUnit unit) throws InterruptedException {
        return this.boundLatch.await(timeout, unit);
    }

    private static void shutdownExecutor(ExecutorService executor) {
        if (executor == null || executor.isTerminated()) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static void closeServerSocketQuietly(ServerSocket socket) {
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void closeSocketQuietly(Socket socket) {
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static boolean getBoolConfig(JavacheConfigService configService, JavacheConfigValue key, boolean defaultVal) {
        if (configService == null) {
            return defaultVal;
        }
        final Boolean val = configService.getConfigParam(key, Boolean.class);
        return val != null ? val : defaultVal;
    }

    private static int getIntConfig(JavacheConfigService configService, JavacheConfigValue key, int defaultVal) {
        if (configService == null) {
            return defaultVal;
        }
        final Integer val = configService.getConfigParam(key, Integer.class);
        return val != null ? val : defaultVal;
    }
}
