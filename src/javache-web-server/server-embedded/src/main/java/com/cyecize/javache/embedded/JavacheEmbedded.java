package com.cyecize.javache.embedded;

import com.cyecize.StartUp;
import com.cyecize.broccolina.SoletDispatcher;
import com.cyecize.ioc.MagicInjector;
import com.cyecize.ioc.config.MagicConfiguration;
import com.cyecize.ioc.services.DependencyContainer;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.api.IoC;
import com.cyecize.javache.core.ServerImpl;
import com.cyecize.javache.embedded.internal.JavacheConfigBeanCreator;
import com.cyecize.javache.embedded.internal.JavacheEmbeddedComponent;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.javache.services.RequestHandlerLoadingService;
import com.cyecize.toyote.handlers.ToyoteRequestHandler;
import com.cyecize.websocket.handler.WebSocketRequestHandler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class JavacheEmbedded {

    public static void startServer(Class<?> mainClass) {
        startServer(null, mainClass);
    }

    public static void startServer(Integer port, Class<?> mainClass) {
        startServer(port, new HashMap<>(), mainClass);
    }

    public static void startServer(Integer port, Map<String, Object> config, Class<?> mainClass) {
        startServer(port, config, mainClass, null);
    }

    public static void startServer(Integer port, Map<String, Object> config, Class<?> mainClass, Runnable onServerLoadedEvent) {
        LoggingService loggingService = null;

        try {
            final BootstrapResult bootstrap = bootstrap(port, config, mainClass);
            loggingService = bootstrap.loggingService;

            final Thread shutdownHook = new Thread(() -> {
                bootstrap.server.stop();
                try {
                    bootstrap.dependencyContainer.close();
                } catch (Exception ignored) {
                }
            }, "javache-embedded-shutdown");
            Runtime.getRuntime().addShutdownHook(shutdownHook);

            if (onServerLoadedEvent != null) {
                onServerLoadedEvent.run();
            }

            bootstrap.server.run();
        } catch (Exception ex) {
            if (loggingService != null) {
                loggingService.printStackTrace(ex);
            } else {
                ex.printStackTrace();
            }

            System.exit(1);
        }
    }

    /**
     * Starts an embedded Javache server asynchronously and waits until its listening socket
     * is bound (supporting {@code port = 0} for ephemeral port allocation).
     */
    public static EmbeddedServer startServerAsync(Integer port, Map<String, Object> config, Class<?> mainClass) {
        final BootstrapResult bootstrap = bootstrap(port, config != null ? new HashMap<>(config) : new HashMap<>(), mainClass);
        final AtomicReference<Throwable> startupError = new AtomicReference<>();

        final Thread serverThread = Thread.ofPlatform().name("javache-embedded-accept").daemon(true).start(() -> {
            try {
                bootstrap.server.run();
            } catch (Throwable t) {
                startupError.set(t);
            }
        });

        try {
            if (!bootstrap.server.awaitBound(10, TimeUnit.SECONDS)) {
                bootstrap.server.stop();
                throw new IllegalStateException("Timed out waiting for embedded Javache server to bind.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            bootstrap.server.stop();
            throw new RuntimeException(e);
        }

        if (startupError.get() != null) {
            throw new RuntimeException("Embedded Javache server failed to start.", startupError.get());
        }

        final Thread shutdownHook = new Thread(() -> {
            bootstrap.server.stop();
            try {
                bootstrap.dependencyContainer.close();
            } catch (Exception ignored) {
            }
        }, "javache-embedded-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdownHook);

        return new EmbeddedServer(bootstrap.server, bootstrap.dependencyContainer, serverThread, shutdownHook);
    }

    private static synchronized BootstrapResult bootstrap(Integer port, Map<String, Object> config, Class<?> mainClass) {
        final MagicConfiguration magicConfiguration = new MagicConfiguration()
                .scanning()
                .addCustomServiceAnnotation(JavacheEmbeddedComponent.class)
                .addAdditionalScanRoot(StartUp.class)
                .addAdditionalScanRoot(ToyoteRequestHandler.class)
                .addAdditionalScanRoot(SoletDispatcher.class)
                .addAdditionalScanRoot(WebSocketRequestHandler.class)
                .and()
                .build();

        JavacheConfigBeanCreator.config = config != null ? config : new HashMap<>();
        JavacheConfigBeanCreator.mainClass = mainClass;
        JavacheConfigBeanCreator.port = port;

        final DependencyContainer dependencyContainer = MagicInjector.run(JavacheEmbedded.class, magicConfiguration);
        IoC.setJavacheDependencyContainer(dependencyContainer);
        IoC.setRequestHandlersDependencyContainer(dependencyContainer);

        final LoggingService loggingService = dependencyContainer.getService(LoggingService.class);

        dependencyContainer.getService(RequestHandlerLoadingService.class).loadRequestHandlers(
                new ArrayList<>(), null, null
        );

        final JavacheConfigService configService = dependencyContainer.getService(JavacheConfigService.class);
        final ServerImpl server = new ServerImpl(
                configService.getConfigParam(JavacheConfigValue.SERVER_PORT, int.class),
                loggingService,
                dependencyContainer.getService(RequestHandlerLoadingService.class),
                configService
        );

        return new BootstrapResult(server, dependencyContainer, loggingService);
    }

    private record BootstrapResult(ServerImpl server, DependencyContainer dependencyContainer, LoggingService loggingService) {
    }
}
