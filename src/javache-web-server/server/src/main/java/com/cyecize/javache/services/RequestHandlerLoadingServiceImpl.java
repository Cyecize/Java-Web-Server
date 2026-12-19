package com.cyecize.javache.services;

import com.cyecize.WebConstants;
import com.cyecize.ioc.MagicInjector;
import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.config.MagicConfiguration;
import com.cyecize.ioc.services.DependencyContainer;
import com.cyecize.javache.api.IoC;
import com.cyecize.javache.api.JavacheComponent;
import com.cyecize.javache.api.RequestDestroyHandler;
import com.cyecize.javache.api.RequestHandler;
import com.cyecize.javache.common.JavacheURLClassLoader;

import java.io.File;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@JavacheComponent
public class RequestHandlerLoadingServiceImpl implements RequestHandlerLoadingService {

    private final List<RequestHandler> requestHandlers;

    private final List<RequestDestroyHandler> destroyHandlers;

    @Autowired
    public RequestHandlerLoadingServiceImpl() {
        this.requestHandlers = new LinkedList<>();
        this.destroyHandlers = new ArrayList<>();
    }

    /**
     * Scans the lib files to find JARs with the names like the request handlers.
     * Runs them with {@link MagicInjector}.
     *
     * @param requestHandlerFileNames - list of request handler JAR files.
     * @param libURLs                 - user provided global scoped libraries.
     * @param apiURLs                 - API libraries.
     */
    @Override
    public void loadRequestHandlers(List<String> requestHandlerFileNames, Map<File, URL> libURLs, Map<File, URL> apiURLs) {

        IoC.setApiClassLoader(new JavacheURLClassLoader(apiURLs.values().toArray(URL[]::new)));
        IoC.setRequestHandlersClassLoader(new JavacheURLClassLoader(libURLs.values().toArray(URL[]::new), IoC.getApiClassLoader()));

        final MagicConfiguration magicConfiguration = new MagicConfiguration()
                .scanning()
                .addCustomServiceAnnotations(WebConstants.JAVACHE_IOC_CONFIGURATION.scanning().getCustomServiceAnnotations())
                .setClassLoader(IoC.getRequestHandlersClassLoader())
                .and()
                .instantiations()
                .addProvidedServices(IoC.getJavacheDependencyContainer().getAllServices())
                .and()
                .build();

        final java.util.List<File> handlerJars = new ArrayList<>();
        libURLs.keySet().stream()
                .filter(jarFile -> requestHandlerFileNames.stream().anyMatch(rh -> jarFile.getName().endsWith(rh + ".jar")))
                .forEach(handlerJars::add);
        apiURLs.keySet().stream()
                .filter(jarFile -> requestHandlerFileNames.stream().anyMatch(rh -> jarFile.getName().endsWith(rh + ".jar")))
                .forEach(handlerJars::add);

        final DependencyContainer requestHandlersDependencyContainer = MagicInjector.run(
                handlerJars.toArray(File[]::new),
                magicConfiguration
        );

        IoC.setRequestHandlersDependencyContainer(requestHandlersDependencyContainer);

        this.initRequestHandlers(requestHandlersDependencyContainer);
    }

    /**
     * Filters out {@link RequestHandler} implementations from the provided dependency container, sorts them
     * by their order config and then initializes them.
     *
     * @param requestHandlersDependencyContainer -
     */
    private void initRequestHandlers(DependencyContainer requestHandlersDependencyContainer) {
        this.requestHandlers.addAll(
                requestHandlersDependencyContainer.getImplementations(RequestHandler.class)
                        .stream()
                        .map(sd -> (RequestHandler) sd.getInstance())
                        .sorted(Comparator.comparingInt(RequestHandler::order))
                        .collect(Collectors.toList())
        );

        this.destroyHandlers.addAll(
                requestHandlersDependencyContainer.getImplementations(RequestDestroyHandler.class)
                        .stream()
                        .map(sd -> (RequestDestroyHandler) sd.getInstance())
                        .collect(Collectors.toList())
        );

        this.requestHandlers.forEach(RequestHandler::init);
    }

    @Override
    public List<RequestHandler> getRequestHandlers() {
        return Collections.unmodifiableList(this.requestHandlers);
    }

    @Override
    public List<RequestDestroyHandler> getRequestDestroyHandlers() {
        return Collections.unmodifiableList(this.destroyHandlers);
    }
}
