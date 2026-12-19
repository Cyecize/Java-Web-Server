package com.cyecize.javache.embedded;

import com.cyecize.StartUp;
import com.cyecize.broccolina.SoletDispatcher;
import com.cyecize.ioc.MagicInjector;
import com.cyecize.ioc.config.MagicConfiguration;
import com.cyecize.ioc.services.DependencyContainer;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.api.IoC;
import com.cyecize.javache.core.Server;
import com.cyecize.javache.core.ServerImpl;
import com.cyecize.javache.embedded.internal.JavacheConfigBeanCreator;
import com.cyecize.javache.embedded.internal.JavacheEmbeddedComponent;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.javache.services.RequestHandlerLoadingService;
import com.cyecize.toyote.handlers.ToyoteRequestHandler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public class JavacheEmbedded {

    public static void startServer(Class<?> mainClass) {
        startServer(null, mainClass);
    }

    public static void startServer(Integer port, Class<?> mainClass) {
        startServer(port, new HashMap<>(), mainClass);
    }

    public static void startServer(Integer port, Map<String, Object> config, Class<?> mainClass, Runnable onServerLoadedEvent) {
        LoggingService loggingService = null;

        try {

            final MagicConfiguration magicConfiguration = new MagicConfiguration()
                    .scanning()
                    .addCustomServiceAnnotation(JavacheEmbeddedComponent.class)
                    .addAdditionalScanRoot(StartUp.class)
                    .addAdditionalScanRoot(ToyoteRequestHandler.class)
                    .addAdditionalScanRoot(SoletDispatcher.class)
                    .and()
                    .build();

            JavacheConfigBeanCreator.config = config;
            JavacheConfigBeanCreator.mainClass = mainClass;
            JavacheConfigBeanCreator.port = port;

            final DependencyContainer dependencyContainer = MagicInjector.run(JavacheEmbedded.class, magicConfiguration);
            IoC.setJavacheDependencyContainer(dependencyContainer);
            IoC.setRequestHandlersDependencyContainer(dependencyContainer);

            loggingService = dependencyContainer.getService(LoggingService.class);

            dependencyContainer.getService(RequestHandlerLoadingService.class).loadRequestHandlers(
                    new ArrayList<>(), null, null
            );

            final JavacheConfigService configService = dependencyContainer.getService(JavacheConfigService.class);
            final Server server = new ServerImpl(
                    configService.getConfigParam(JavacheConfigValue.SERVER_PORT, int.class),
                    dependencyContainer.getService(LoggingService.class),
                    dependencyContainer.getService(RequestHandlerLoadingService.class),
                    configService
            );

            if (onServerLoadedEvent != null) {
                onServerLoadedEvent.run();
            }

            server.run();
        } catch (Exception ex) {
            if (loggingService != null) {
                loggingService.printStackTrace(ex);
            } else {
                ex.printStackTrace();
            }

            System.exit(1);
        }
    }

    public static void startServer(Integer port, Map<String, Object> config, Class<?> mainClass) {
        startServer(port, config, mainClass, null);
    }
}
