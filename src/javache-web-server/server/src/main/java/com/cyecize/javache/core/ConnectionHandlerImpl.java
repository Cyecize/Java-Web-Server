package com.cyecize.javache.core;

import com.cyecize.javache.api.RequestDestroyHandler;
import com.cyecize.javache.api.RequestHandler;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.SharedDataPropertyNames;
import com.cyecize.javache.services.LoggingService;

import java.io.IOException;
import java.net.Socket;
import java.util.List;

public class ConnectionHandlerImpl implements Runnable {

    private final Socket clientSocket;

    private final List<RequestHandler> requestHandlers;

    private final List<RequestDestroyHandler> requestDestroyHandlers;

    private final LoggingService loggingService;

    public ConnectionHandlerImpl(Socket clientSocket, List<RequestHandler> requestHandlers,
                                 List<RequestDestroyHandler> requestDestroyHandlers,
                                 LoggingService loggingService) {
        this.clientSocket = clientSocket;
        this.requestHandlers = requestHandlers;
        this.requestDestroyHandlers = requestDestroyHandlers;
        this.loggingService = loggingService;
    }

    @Override
    public void run() {
        final RequestHandlerSharedData sharedData = new RequestHandlerSharedData();
        sharedData.addObject(SharedDataPropertyNames.CLIENT_CONNECTION, this.clientSocket);

        try {
            this.processClientConnection(sharedData);
        } catch (Throwable e) {
            this.loggingService.printStackTrace(e);
        } finally {
            this.runDestroyHandlers(sharedData);
            this.closeSocketSafely();
        }
    }

    private void processClientConnection(RequestHandlerSharedData sharedData) throws IOException {
        for (RequestHandler requestHandler : this.requestHandlers) {
            boolean requestHandled = requestHandler.handleRequest(
                    this.clientSocket.getInputStream(),
                    this.clientSocket.getOutputStream(),
                    sharedData
            );

            if (requestHandled) {
                break;
            }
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
