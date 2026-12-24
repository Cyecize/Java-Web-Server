package com.cyecize.summer.areas.template.services;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.SoletConfig;
import com.cyecize.solet.SoletConstants;
import com.cyecize.summer.areas.routing.exceptions.ViewNotFoundException;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.areas.startup.services.UserConfigService;
import com.cyecize.summer.areas.template.annotations.TemplateService;
import com.cyecize.summer.areas.template.exceptions.TemplateRenderException;
import com.cyecize.summer.areas.template.functions.JTwigFieldErrorsFunction;
import com.cyecize.summer.areas.template.functions.JTwigHasRoleFunction;
import com.cyecize.summer.areas.template.functions.JTwigPathFunction;
import com.cyecize.summer.areas.template.functions.JTwigUrlFunction;
import com.cyecize.summer.areas.validation.models.RedirectedBindingResult;
import com.cyecize.summer.common.annotations.Service;
import com.cyecize.summer.common.models.Model;
import com.cyecize.summer.constants.RoutingConstants;
import org.jtwig.JtwigTemplate;
import org.jtwig.environment.EnvironmentConfiguration;
import org.jtwig.environment.EnvironmentConfigurationBuilder;
import org.jtwig.exceptions.JtwigException;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TemplateRenderingTwigService implements TemplateRenderingService {

    private static final String GLOBAL_VAR_USER = "user";

    private static final String GLOBAL_VAR_REQUEST = "request";

    private static final String TEMPLATE_NOT_FOUND_FORMAT = "Template \"%s\" not found under resources/templates/%s";

    private static final String TEMPLATE_CACHE_PROPERTY = "summer.templates.cache";

    private static final String TEMPLATE_AUTO_ESCAPE_PROPERTY = "summer.templates.autoEscape";

    private final SoletConfig soletConfig;

    private final HttpSoletRequest soletRequest;

    private final Principal principal;

    private final RedirectedBindingResult redirectedBindingResult;

    private final ConcurrentHashMap<String, JtwigTemplate> templateCache = new ConcurrentHashMap<>();

    private Map<String, Object> templateServices = Map.of();

    private EnvironmentConfiguration twigEnvironmentConfig;

    private Path templatesRootPath;

    private boolean cacheEnabled = true;

    public TemplateRenderingTwigService(SoletConfig soletConfig,
                                        HttpSoletRequest soletRequest,
                                        Principal principal,
                                        RedirectedBindingResult redirectedBindingResult) {
        this.soletConfig = soletConfig;
        this.soletRequest = soletRequest;
        this.principal = principal;
        this.redirectedBindingResult = redirectedBindingResult;
    }

    @Override
    public void initialize(DependencyContainer dependencyContainer) {
        final String autoEscape = resolveAutoEscapeEngine(this.soletConfig, dependencyContainer);
        this.initTwigEnvironment(autoEscape);
        final String workingDir = this.soletConfig.getAttribute(SoletConstants.SOLET_CFG_WORKING_DIR).toString();
        final Path rawRoot = Path.of(workingDir, RoutingConstants.TEMPLATES_DIRECTORY).toAbsolutePath().normalize();
        this.templatesRootPath = resolveCanonicalPath(rawRoot);
        this.cacheEnabled = resolveCacheEnabled(this.soletConfig, dependencyContainer);
        this.initTemplateServices(dependencyContainer);
    }

    @Override
    public String render(String view, Model model) throws ViewNotFoundException {
        if (view == null || view.isBlank()) {
            throw new ViewNotFoundException("Template view name must not be empty.");
        }

        String normalizedView = view.replace('\\', '/');
        while (normalizedView.startsWith("/")) {
            normalizedView = normalizedView.substring(1);
        }

        // Prevent template path traversal outside templates root
        if (normalizedView.contains("..") || normalizedView.indexOf('\0') >= 0) {
            throw new ViewNotFoundException(String.format(TEMPLATE_NOT_FOUND_FORMAT, view, view));
        }

        final JtwigTemplate template = this.resolveTemplate(normalizedView, view);
        this.addGlobalVars(model);
        try {
            return template.render(model);
        } catch (JtwigException ex) {
            throw new TemplateRenderException("Failed to render template \"" + view + "\": " + ex.getMessage(), ex);
        } finally {
            // JTwig 5.87 does not clear its ThreadLocal/InheritableThreadLocal holders in a finally block;
            // clean up explicitly so failed renders never leak Model/UserDetails across Keep-Alive Virtual Threads.
            org.jtwig.render.context.RenderContextHolder.remove();
            org.jtwig.environment.EnvironmentHolder.remove();
        }
    }

    private JtwigTemplate resolveTemplate(String normalizedView, String originalView) throws ViewNotFoundException {
        if (this.cacheEnabled) {
            final JtwigTemplate cached = this.templateCache.get(normalizedView);
            if (cached != null) {
                return cached;
            }
        }

        final JtwigTemplate loaded = this.loadTemplate(normalizedView, originalView);
        if (this.cacheEnabled) {
            this.templateCache.put(normalizedView, loaded);
        }
        return loaded;
    }

    private JtwigTemplate loadTemplate(String normalizedView, String originalView) throws ViewNotFoundException {
        if (this.templatesRootPath != null) {
            final Path resolved = this.templatesRootPath.resolve(normalizedView).normalize();
            if (!resolved.startsWith(this.templatesRootPath)) {
                throw new ViewNotFoundException(String.format(TEMPLATE_NOT_FOUND_FORMAT, originalView, originalView));
            }
            if (Files.isRegularFile(resolved)) {
                try {
                    final Path canonicalRoot = resolveCanonicalPath(this.templatesRootPath);
                    final Path canonicalFile = resolved.toFile().getCanonicalFile().toPath();
                    if (!canonicalFile.startsWith(canonicalRoot)) {
                        throw new ViewNotFoundException(String.format(TEMPLATE_NOT_FOUND_FORMAT, originalView, originalView));
                    }
                    return JtwigTemplate.fileTemplate(canonicalFile.toString(), this.twigEnvironmentConfig);
                } catch (IOException ex) {
                    throw new ViewNotFoundException(String.format(TEMPLATE_NOT_FOUND_FORMAT, originalView, originalView), ex);
                } catch (JtwigException ex) {
                    throw new TemplateRenderException("Syntax error in template \"" + originalView + "\": " + ex.getMessage(), ex);
                }
            }
        }

        // Classpath fallback (templates/<view>) for embedded JARs and tests
        final String classpathLocation = "templates/" + normalizedView;
        final ClassLoader cl = Thread.currentThread().getContextClassLoader();
        final URL resourceUrl = cl != null ? cl.getResource(classpathLocation) : null;
        if (resourceUrl != null) {
            try {
                return JtwigTemplate.classpathTemplate(classpathLocation, this.twigEnvironmentConfig);
            } catch (JtwigException ex) {
                throw new TemplateRenderException("Syntax error in template \"" + originalView + "\": " + ex.getMessage(), ex);
            }
        }

        throw new ViewNotFoundException(String.format(TEMPLATE_NOT_FOUND_FORMAT, originalView, originalView));
    }

    private void addGlobalVars(Model model) {
        model.addAttribute(GLOBAL_VAR_USER, this.principal.getUser());
        model.addAttribute(GLOBAL_VAR_REQUEST, this.soletRequest);

        for (Map.Entry<String, Object> serviceEntry : this.templateServices.entrySet()) {
            model.addAttribute(serviceEntry.getKey(), serviceEntry.getValue());
        }
    }

    private void initTwigEnvironment(String initialEscapeEngine) {
        Java25SafeJtwigReflection.install();
        this.twigEnvironmentConfig = EnvironmentConfigurationBuilder
                .configuration()
                .escape()
                .withInitialEngine(initialEscapeEngine)
                .and()
                .resources()
                .withDefaultInputCharset(StandardCharsets.UTF_8)
                .and()
                .render()
                .withOutputCharset(StandardCharsets.UTF_8)
                .and()
                .functions()
                .add(new JTwigPathFunction(this.soletRequest))
                .add(new JTwigHasRoleFunction(this.principal))
                .add(new JTwigFieldErrorsFunction(this.redirectedBindingResult))
                .add(new JTwigUrlFunction(this.soletRequest))
                .and()
                .build();
    }

    private void initTemplateServices(DependencyContainer dependencyContainer) {
        final Map<String, Object> services = new HashMap<>();
        if (dependencyContainer != null) {
            dependencyContainer.getServicesByAnnotation(TemplateService.class).forEach(sd -> {
                final String serviceNameInTemplate = ((TemplateService) sd.getAnnotation()).serviceNameInTemplate();
                services.put(serviceNameInTemplate, sd.getInstance());
            });
        }
        this.templateServices = services;
    }

    private static Path resolveCanonicalPath(Path path) {
        try {
            return path.toFile().getCanonicalFile().toPath();
        } catch (IOException ex) {
            return path.toAbsolutePath().normalize();
        }
    }

    private static Object resolveProperty(SoletConfig soletConfig, DependencyContainer dependencyContainer, String key) {
        if (soletConfig != null) {
            final Object attr = soletConfig.getAttribute(key);
            if (attr != null) {
                return attr;
            }
        }
        if (dependencyContainer != null) {
            final UserConfigService userConfig = dependencyContainer.getService(UserConfigService.class);
            if (userConfig != null && userConfig.getUserProvidedConfig() != null) {
                return userConfig.getUserProvidedConfig().get(key);
            }
        }
        return null;
    }

    private static boolean resolveCacheEnabled(SoletConfig soletConfig, DependencyContainer dependencyContainer) {
        final Object raw = resolveProperty(soletConfig, dependencyContainer, TEMPLATE_CACHE_PROPERTY);
        if (raw == null) {
            return true;
        }
        return Boolean.parseBoolean(raw.toString());
    }

    private static String resolveAutoEscapeEngine(SoletConfig soletConfig, DependencyContainer dependencyContainer) {
        final Object raw = resolveProperty(soletConfig, dependencyContainer, TEMPLATE_AUTO_ESCAPE_PROPERTY);
        if (raw == null) {
            return "none";
        }
        final String normalized = raw.toString().trim().toLowerCase(java.util.Locale.ROOT);
        if (normalized.isEmpty() || "false".equals(normalized) || "none".equals(normalized)) {
            return "none";
        }
        if ("true".equals(normalized) || "html".equals(normalized)) {
            return "html";
        }
        if ("js".equals(normalized) || "javascript".equals(normalized)) {
            return "js";
        }
        throw new IllegalArgumentException(
                "Unsupported " + TEMPLATE_AUTO_ESCAPE_PROPERTY + " value '" + raw + "'. Supported: none, html, js."
        );
    }
}
