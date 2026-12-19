package com.cyecize.javache.core;

import com.cyecize.javache.services.LoggingService;
import com.cyecize.javache.services.RequestHandlerLoadingService;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;

public class ServerImpl implements Server {

    private static final int SOCKET_TIMEOUT_MILLISECONDS = 60000;

    private static final String LISTENING_MESSAGE_FORMAT = "http://localhost:%d";

    private final int port;

    private final LoggingService loggingService;

    private final RequestHandlerLoadingService requestHandlerLoadingService;

    public ServerImpl(int port, LoggingService loggingService, RequestHandlerLoadingService requestHandlerLoadingService) {
        this.port = port;
        this.loggingService = loggingService;
        this.requestHandlerLoadingService = requestHandlerLoadingService;
    }

    /**
     * Listens for connections and passes them to a new thread where the connection is handled.
     */
    @Override
    public void run() throws IOException {
        final ServerSocket serverSocket = new ServerSocket(this.port);
        serverSocket.setSoTimeout(SOCKET_TIMEOUT_MILLISECONDS);

        this.loggingService.info(String.format(LISTENING_MESSAGE_FORMAT, this.port));

        while (!serverSocket.isClosed()) {
            try {
                final Socket clientSocket = serverSocket.accept();
                try {
                    clientSocket.setSoTimeout(SOCKET_TIMEOUT_MILLISECONDS);
                } catch (IOException ex) {
                    this.loggingService.warning("Failed to configure accepted socket: " + ex.getMessage());
                    try { clientSocket.close(); } catch (IOException ignored) {}
                    continue;
                }

                final Thread thread = new Thread(new ConnectionHandlerImpl(
                        clientSocket,
                        this.requestHandlerLoadingService.getRequestHandlers(),
                        this.requestHandlerLoadingService.getRequestDestroyHandlers(),
                        this.loggingService
                ));

                thread.start();
            } catch (SocketTimeoutException ignored) {
            } catch (IOException ex) {
                if (serverSocket.isClosed()) {
                    break;
                }
                this.loggingService.printStackTrace(ex);
            }
        }
    }
}
