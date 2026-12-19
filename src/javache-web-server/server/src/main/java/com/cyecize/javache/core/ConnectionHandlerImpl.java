package com.cyecize.javache.core;

import com.cyecize.javache.api.RequestDestroyHandler;
import com.cyecize.javache.api.RequestHandler;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.SharedDataPropertyNames;
import com.cyecize.javache.services.LoggingService;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.List;

public class ConnectionHandlerImpl implements Runnable {

    private static final int STREAM_BUFFER_SIZE = 8192;
    private static final int DEFAULT_ACTIVE_TIMEOUT_MS = 60_000;
    private static final int DEFAULT_KEEP_ALIVE_TIMEOUT_MS = 15_000;
    private static final int DEFAULT_KEEP_ALIVE_MAX_REQUESTS = 100;

    private final Socket clientSocket;

    private final List<RequestHandler> requestHandlers;

    private final List<RequestDestroyHandler> requestDestroyHandlers;

    private final LoggingService loggingService;

    private final boolean keepAliveEnabled;

    private final int keepAliveTimeoutMs;

    private final int keepAliveMaxRequests;

    public ConnectionHandlerImpl(Socket clientSocket, List<RequestHandler> requestHandlers,
                                 List<RequestDestroyHandler> requestDestroyHandlers,
                                 LoggingService loggingService) {
        this(clientSocket, requestHandlers, requestDestroyHandlers, loggingService,
                true, DEFAULT_KEEP_ALIVE_TIMEOUT_MS, DEFAULT_KEEP_ALIVE_MAX_REQUESTS);
    }

    public ConnectionHandlerImpl(Socket clientSocket, List<RequestHandler> requestHandlers,
                                 List<RequestDestroyHandler> requestDestroyHandlers,
                                 LoggingService loggingService,
                                 boolean keepAliveEnabled,
                                 int keepAliveTimeoutMs,
                                 int keepAliveMaxRequests) {
        this.clientSocket = clientSocket;
        this.requestHandlers = requestHandlers;
        this.requestDestroyHandlers = requestDestroyHandlers;
        this.loggingService = loggingService;
        this.keepAliveEnabled = keepAliveEnabled;
        this.keepAliveTimeoutMs = Math.max(keepAliveTimeoutMs, 1000);
        this.keepAliveMaxRequests = Math.max(keepAliveMaxRequests, 1);
    }

    @Override
    public void run() {
        try {
            final InputStream rawIn = this.clientSocket.getInputStream();
            final OutputStream rawOut = this.clientSocket.getOutputStream();
            final BufferedInputStream bufferedIn = rawIn instanceof BufferedInputStream bis
                    ? bis
                    : new BufferedInputStream(rawIn, STREAM_BUFFER_SIZE);
            final BufferedOutputStream bufferedOut = rawOut instanceof BufferedOutputStream bos
                    ? bos
                    : new BufferedOutputStream(rawOut, STREAM_BUFFER_SIZE);

            int requestsServed = 0;

            while (!this.clientSocket.isClosed() && requestsServed < this.keepAliveMaxRequests) {
                if (requestsServed > 0) {
                    if (!this.waitForNextKeepAliveRequest(bufferedIn)) {
                        break;
                    }
                    this.setSocketTimeoutSafely(DEFAULT_ACTIVE_TIMEOUT_MS);
                }

                final RequestHandlerSharedData sharedData = new RequestHandlerSharedData();
                sharedData.addObject(SharedDataPropertyNames.CLIENT_CONNECTION, this.clientSocket);
                sharedData.addObject(SharedDataPropertyNames.CLIENT_INPUT_STREAM, bufferedIn);
                sharedData.addObject(SharedDataPropertyNames.CLIENT_OUTPUT_STREAM, bufferedOut);

                final boolean allowMoreRequests = this.keepAliveEnabled
                        && (requestsServed + 1 < this.keepAliveMaxRequests);
                if (!allowMoreRequests) {
                    sharedData.putObject(SharedDataPropertyNames.CONNECTION_KEEP_ALIVE, Boolean.FALSE);
                }

                boolean requestHandled = false;
                try {
                    requestHandled = this.processClientConnection(bufferedIn, bufferedOut, sharedData);
                    this.flushSafely(bufferedOut);
                } catch (Throwable e) {
                    this.loggingService.printStackTrace(e);
                    sharedData.putObject(SharedDataPropertyNames.CONNECTION_KEEP_ALIVE, Boolean.FALSE);
                } finally {
                    this.runDestroyHandlers(sharedData);
                }

                requestsServed++;

                if (Boolean.TRUE.equals(sharedData.getObject(SharedDataPropertyNames.CONNECTION_UPGRADED))) {
                    break;
                }

                final boolean keepAlive = allowMoreRequests
                        && requestHandled
                        && Boolean.TRUE.equals(sharedData.getObject(SharedDataPropertyNames.CONNECTION_KEEP_ALIVE));
                if (!keepAlive) {
                    break;
                }
            }
        } catch (Throwable e) {
            this.loggingService.printStackTrace(e);
        } finally {
            this.closeSocketSafely();
        }
    }

    private boolean waitForNextKeepAliveRequest(BufferedInputStream bufferedIn) {
        try {
            this.setSocketTimeoutSafely(this.keepAliveTimeoutMs);
            bufferedIn.mark(1);
            final int firstByte = bufferedIn.read();
            if (firstByte == -1) {
                return false;
            }
            bufferedIn.reset();
            return true;
        } catch (SocketTimeoutException | SocketException ignored) {
            return false;
        } catch (IOException ignored) {
            return false;
        }
    }

    private void setSocketTimeoutSafely(int timeoutMs) {
        try {
            if (!this.clientSocket.isClosed() && this.clientSocket.isConnected()) {
                this.clientSocket.setSoTimeout(timeoutMs);
            }
        } catch (SocketException ignored) {
        }
    }

    private boolean processClientConnection(InputStream inputStream,
                                            OutputStream outputStream,
                                            RequestHandlerSharedData sharedData) throws IOException {
        for (RequestHandler requestHandler : this.requestHandlers) {
            final boolean requestHandled = requestHandler.handleRequest(
                    inputStream,
                    outputStream,
                    sharedData
            );

            if (requestHandled) {
                return true;
            }
        }
        return false;
    }

    private void flushSafely(OutputStream outputStream) {
        try {
            if (!this.clientSocket.isClosed()) {
                outputStream.flush();
            }
        } catch (IOException ignored) {
        }
    }

    private void runDestroyHandlers(RequestHandlerSharedData sharedData) {
        if (this.requestDestroyHandlers == null) {
            return;
        }
        for (RequestDestroyHandler destroyHandler : this.requestDestroyHandlers) {
            try {
                destroyHandler.destroy(sharedData);
            } catch (Throwable t) {
                this.loggingService.printStackTrace(t);
            }
        }
    }

    private void closeSocketSafely() {
        try {
            if (!this.clientSocket.isClosed()) {
                this.clientSocket.close();
            }
        } catch (IOException e) {
            this.loggingService.printStackTrace(e);
        }
    }
}
