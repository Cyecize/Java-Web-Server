package com.cyecize.summer;

import com.cyecize.ioc.config.MagicConfiguration;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.javache.api.ResourceAccessGuard;
import com.cyecize.javache.api.ResourceAccessGuardRegistry;
import com.cyecize.solet.HttpSolet;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.solet.SoletConfig;
import com.cyecize.solet.SoletConstants;
import com.cyecize.solet.SoletLogger;
import com.cyecize.solet.WebSolet;
import com.cyecize.summer.areas.routing.models.ActionMethod;
import com.cyecize.summer.areas.routing.services.ActionMethodInvokingServiceImpl;
import com.cyecize.summer.areas.routing.services.ActionMethodResultHandlerImpl;
import com.cyecize.summer.areas.routing.services.InterceptorInvokerServiceImpl;
import com.cyecize.summer.areas.routing.services.RequestProcessor;
import com.cyecize.summer.areas.routing.services.RequestProcessorImpl;
import com.cyecize.summer.areas.security.SummerResourceAccessGuard;
import com.cyecize.summer.areas.security.models.SecurityConfig;
import com.cyecize.summer.areas.startup.models.SummerAppContext;
import com.cyecize.summer.areas.startup.resolvers.ConfigurationDependencyResolver;
import com.cyecize.summer.areas.startup.resolvers.SoletLoggerDependencyResolver;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.areas.startup.services.UserConfigService;
import com.cyecize.summer.areas.startup.services.UserConfigServiceImpl;
import com.cyecize.summer.areas.startup.util.JavacheConfigServiceUtils;
import com.cyecize.summer.areas.template.services.TemplateRenderingService;
import com.cyecize.summer.areas.template.services.TemplateRenderingTwigService;
import com.cyecize.summer.areas.validation.objectmapper.ObjectMapperHandlerInstantiator;
import com.cyecize.summer.areas.validation.services.DataAdapterStorageService;
import com.cyecize.summer.areas.validation.services.ObjectBindingServiceImpl;
import com.cyecize.summer.areas.validation.services.ObjectValidationService;
import com.cyecize.summer.areas.validation.services.ObjectValidationServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

@WebSolet("/*")
public abstract class DispatcherSolet implements HttpSolet {

    private RequestProcessor requestProcessor;

    private final ThreadLocal<Boolean> hasIntercepted = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private volatile boolean hasInitialized;

    protected SoletConfig soletConfig;

    protected DependencyContainer dependencyContainer;

    private ResourceAccessGuard registeredResourceGuard;

    protected DispatcherSolet() {
    }

    /**
     * Called concurrently on every request (each running on its own Virtual Thread with an
     * isolated thread-local {@code RequestContext}).
     */
    @Override
    public final void service(HttpSoletRequest request, HttpSoletResponse response) {
        this.hasIntercepted.set(this.requestProcessor.processRequest(request, response));
    }

    @Override
    public final boolean isInitialized() {
        return this.hasInitialized;
    }

    @Override
    public final boolean hasIntercepted() {
        return Boolean.TRUE.equals(this.hasIntercepted.get());
    }

    @Override
    public final void afterService() {
        this.hasIntercepted.remove();
    }

    @Override
    public void destroy() {
        if (this.registeredResourceGuard != null) {
            ResourceAccessGuardRegistry.unregister(this.registeredResourceGuard);
            this.registeredResourceGuard = null;
        }
        if (this.dependencyContainer != null) {
            this.dependencyContainer.close();
        }
    }

    @Override
    public final SoletConfig getSoletConfig() {
        return this.soletConfig;
    }

    /**
     * Entry point of the application.
     * Initializes Summer MVC, Magic-IoC, pluggable template rendering, and routing.
     */
    @Override
    public final void init(SoletConfig soletConfig) {
        this.soletConfig = soletConfig;
        this.hasInitialized = true;

        final Map<String, Object> javacheConfig = JavacheConfigServiceUtils.getConfigParams(soletConfig);
        final UserConfigService userConfigService = new UserConfigServiceImpl(soletConfig, javacheConfig);

        final SummerAppContext summerAppContext = SummerAppRunner.run(
                this.getClass(),
                this::configureIoC,
                new ConfigurationDependencyResolver(soletConfig, javacheConfig, userConfigService.getUserProvidedConfig()),
                new SoletLoggerDependencyResolver(soletConfig)
        );

        this.dependencyContainer = summerAppContext.getDependencyContainer();
        this.dependencyContainer.update(SoletConfig.class, soletConfig);

        this.initRequestProcessor(summerAppContext.getActionsByMethod());
        this.registerResourceAccessGuard();
        this.initWebSockets();

        this.onApplicationLoaded();
    }

    private void initWebSockets() {
        final com.cyecize.summer.areas.integrations.websocket.WebSocketBootstrap wsBootstrap =
                this.dependencyContainer.getService(com.cyecize.summer.areas.integrations.websocket.WebSocketBootstrap.class);
        if (wsBootstrap != null) {
            wsBootstrap.initialize(this.dependencyContainer, this.soletConfig);
        }
    }

    private void registerResourceAccessGuard() {
        final com.cyecize.summer.areas.security.config.SecurityFilterChain filterChain =
                this.dependencyContainer.getService(com.cyecize.summer.areas.security.config.SecurityFilterChain.class);
        final SecurityConfig securityConfig = this.dependencyContainer.getService(SecurityConfig.class);
        if (filterChain != null || securityConfig != null) {
            this.registeredResourceGuard = new SummerResourceAccessGuard(this.soletConfig, filterChain, securityConfig);
            ResourceAccessGuardRegistry.register(this.registeredResourceGuard);
        }
    }

    private void initRequestProcessor(Map<String, Set<ActionMethod>> actionMethods) {
        final DataAdapterStorageService dataAdapterStorageService = this.dependencyContainer
                .getService(DataAdapterStorageService.class);

        this.dependencyContainer.getService(ObjectMapper.class).setHandlerInstantiator(new ObjectMapperHandlerInstantiator(
                this.dependencyContainer
        ));

        final TemplateRenderingService templateRenderingService = this.resolveTemplateRenderingService();
        templateRenderingService.initialize(this.dependencyContainer);

        final ObjectValidationService objectValidationService = new ObjectValidationServiceImpl(this.dependencyContainer);
        this.dependencyContainer.update(ObjectValidationService.class, objectValidationService);

        this.requestProcessor = new RequestProcessorImpl(
                (SoletLogger) this.getSoletConfig().getAttribute(SoletConstants.SOLET_CONFIG_LOGGER),
                new ActionMethodInvokingServiceImpl(
                        this.dependencyContainer,
                        new ObjectBindingServiceImpl(this.dependencyContainer, dataAdapterStorageService),
                        objectValidationService,
                        dataAdapterStorageService,
                        actionMethods
                ),
                new ActionMethodResultHandlerImpl(this.dependencyContainer, templateRenderingService),
                new InterceptorInvokerServiceImpl(this.dependencyContainer),
                this.dependencyContainer
        );
    }

    /**
     * Resolves the active {@link TemplateRenderingService}.
     * Automatically prefers any application-provided implementation (or {@code @Primary} bean)
     * over the built-in {@link TemplateRenderingTwigService}.
     */
    private TemplateRenderingService resolveTemplateRenderingService() {
        final Collection<ServiceDetails> implementations = this.dependencyContainer
                .getImplementations(TemplateRenderingService.class);

        ServiceDetails primaryUserImpl = null;
        ServiceDetails fallbackUserImpl = null;

        for (ServiceDetails sd : implementations) {
            if (sd.getServiceType() == TemplateRenderingTwigService.class) {
                continue;
            }
            if (sd.isPrimary()) {
                primaryUserImpl = sd;
                break;
            }
            if (fallbackUserImpl == null) {
                fallbackUserImpl = sd;
            }
        }

        if (primaryUserImpl != null) {
            return (TemplateRenderingService) primaryUserImpl.getInstance();
        }
        if (fallbackUserImpl != null) {
            return (TemplateRenderingService) fallbackUserImpl.getInstance();
        }
        return this.dependencyContainer.getService(TemplateRenderingTwigService.class);
    }

    /**
     * Extension hook invoked before Magic-IoC runs so applications can register custom
     * {@code DependencyResolver}s, {@code ServiceRegistrar}s, {@code ServicePostProcessor}s,
     * annotation aliases, or additional scan roots.
     */
    protected void configureIoC(MagicConfiguration configuration) {
    }

    /**
     * Lifecycle hook invoked once the Summer application has completely initialized.
     */
    protected void onApplicationLoaded() {
    }
}
