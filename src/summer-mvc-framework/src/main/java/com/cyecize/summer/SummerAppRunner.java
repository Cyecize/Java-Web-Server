package com.cyecize.summer;

import com.cyecize.ioc.MagicInjector;
import com.cyecize.ioc.config.MagicConfiguration;
import com.cyecize.ioc.handlers.DependencyResolver;
import com.cyecize.solet.HttpSolet;
import com.cyecize.summer.areas.startup.callbacks.ComponentScopeHandler;
import com.cyecize.summer.areas.startup.models.SummerAppContext;
import com.cyecize.summer.areas.startup.scopes.SessionScopeProvider;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.areas.startup.services.DependencyContainerImpl;
import com.cyecize.summer.areas.startup.services.SessionScopeManager;
import com.cyecize.summer.areas.startup.services.SessionScopeManagerImpl;
import com.cyecize.summer.areas.startup.util.MagicConfigurationProducer;
import com.cyecize.summer.areas.startup.util.SummerAppContextProducer;

import java.util.List;
import java.util.function.Consumer;

public class SummerAppRunner {

    public static SummerAppContext run(Class<? extends HttpSolet> startupSolet, DependencyResolver... dependencyResolvers) {
        return run(startupSolet, null, dependencyResolvers);
    }

    public static SummerAppContext run(Class<? extends HttpSolet> startupSolet,
                                       Consumer<MagicConfiguration> iocCustomizer,
                                       DependencyResolver... dependencyResolvers) {
        final SessionScopeProvider sessionScopeProvider = new SessionScopeProvider();

        final MagicConfiguration magicConfiguration = MagicConfigurationProducer.getConfiguration(
                startupSolet,
                List.of(dependencyResolvers),
                List.of(new ComponentScopeHandler(sessionScopeProvider)),
                iocCustomizer
        );

        final DependencyContainer dependencyContainer = new DependencyContainerImpl(
                MagicInjector.run(startupSolet, magicConfiguration)
        );

        final SessionScopeManager sessionScopeManager = new SessionScopeManagerImpl();
        sessionScopeManager.initialize(dependencyContainer);
        sessionScopeProvider.setSessionScopeManager(sessionScopeManager);

        return SummerAppContextProducer.createAppContext(dependencyContainer);
    }
}
