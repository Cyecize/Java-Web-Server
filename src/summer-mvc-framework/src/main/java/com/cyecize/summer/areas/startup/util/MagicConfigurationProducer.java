package com.cyecize.summer.areas.startup.util;

import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.NamedInstance;
import com.cyecize.ioc.config.MagicConfiguration;
import com.cyecize.ioc.events.ServiceDetailsCreated;
import com.cyecize.ioc.handlers.DependencyResolver;
import com.cyecize.solet.HttpSolet;
import com.cyecize.summer.areas.security.aspects.PreAuthorizeAspectHandler;
import com.cyecize.summer.areas.security.config.HttpSecurity;
import com.cyecize.summer.areas.security.interceptors.SecurityInterceptor;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.areas.template.services.TemplateRenderingTwigService;
import com.cyecize.summer.areas.validation.constraints.BooleanExactValueConstraint;
import com.cyecize.summer.areas.validation.constraints.FieldMatchConstraint;
import com.cyecize.summer.areas.validation.constraints.MaxConstraint;
import com.cyecize.summer.areas.validation.constraints.MaxLengthConstraint;
import com.cyecize.summer.areas.validation.constraints.MediaTypeConstraint;
import com.cyecize.summer.areas.validation.constraints.MinConstraint;
import com.cyecize.summer.areas.validation.constraints.MinLengthConstraint;
import com.cyecize.summer.areas.validation.constraints.NotEmptyConstraint;
import com.cyecize.summer.areas.validation.constraints.NotNullConstraint;
import com.cyecize.summer.areas.validation.constraints.RegExConstraint;
import com.cyecize.summer.areas.validation.models.BindingResultImpl;
import com.cyecize.summer.areas.validation.models.RedirectedBindingResult;
import com.cyecize.summer.areas.validation.objectmapper.GenericDeserializerConvertedByAnnotation;
import com.cyecize.summer.areas.validation.objectmapper.ObjectMapperBean;
import com.cyecize.summer.areas.validation.services.DataAdapterStorageServiceImpl;
import com.cyecize.summer.common.annotations.BeanConfig;
import com.cyecize.summer.common.annotations.Component;
import com.cyecize.summer.common.annotations.Service;
import com.cyecize.summer.common.models.Model;
import com.cyecize.summer.common.models.ModelAndView;
import com.cyecize.summer.common.models.RedirectAttributes;
import com.cyecize.summer.constants.IocConstants;

import java.lang.annotation.Annotation;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

public final class MagicConfigurationProducer {

    private static final Map<Class<?>, Class<? extends Annotation>> ADDITIONAL_CLASSES_FOR_SCANNING = Collections
            .unmodifiableMap(new HashMap<>() {{
                //platform
                put(SoletRequestAndResponseBean.class, BeanConfig.class);
                put(SoletConfigBean.class, BeanConfig.class);
                put(ObjectValidationServiceBean.class, BeanConfig.class);
                put(ObjectMapperBean.class, BeanConfig.class);
                put(Model.class, Component.class);
                put(ModelAndView.class, Component.class);
                put(RedirectAttributes.class, Component.class);
                put(Principal.class, Component.class);
                put(BindingResultImpl.class, Component.class);
                put(RedirectedBindingResult.class, Component.class);
                put(DataAdapterStorageServiceImpl.class, Component.class);
                put(GenericDeserializerConvertedByAnnotation.class, Component.class);
                put(TemplateRenderingTwigService.class, Service.class);

                //constraints
                put(FieldMatchConstraint.class, Component.class);
                put(BooleanExactValueConstraint.class, Component.class);
                put(MaxConstraint.class, Component.class);
                put(MaxLengthConstraint.class, Component.class);
                put(MediaTypeConstraint.class, Component.class);
                put(MinConstraint.class, Component.class);
                put(MinLengthConstraint.class, Component.class);
                put(NotEmptyConstraint.class, Component.class);
                put(NotNullConstraint.class, Component.class);
                put(RegExConstraint.class, Component.class);

                //security & interceptors
                put(HttpSecurity.class, Component.class);
                put(PreAuthorizeAspectHandler.class, Component.class);
                put(SecurityInterceptor.class, Component.class);
            }});

    public static MagicConfiguration getConfiguration(Class<? extends HttpSolet> startupSolet,
                                                      Collection<DependencyResolver> dependencyResolvers,
                                                      Collection<ServiceDetailsCreated> serviceScannedCallbacks) {
        return getConfiguration(startupSolet, dependencyResolvers, serviceScannedCallbacks, null);
    }

    public static MagicConfiguration getConfiguration(Class<? extends HttpSolet> startupSolet,
                                                      Collection<DependencyResolver> dependencyResolvers,
                                                      Collection<ServiceDetailsCreated> serviceScannedCallbacks,
                                                      Consumer<MagicConfiguration> customizer) {
        final ClassLoader classLoader = startupSolet.getClassLoader();
        final MagicConfiguration configuration = new MagicConfiguration()
                .scanning()
                .addCustomServiceAnnotations(IocConstants.SERVICE_ANNOTATIONS)
                .addAdditionalClassesForScanning(ADDITIONAL_CLASSES_FOR_SCANNING)
                .setClassLoader(classLoader)
                .and();

        // Automatically bridge standard Jakarta / JSR-330 DI annotations (e.g., for MapStruct generated mappers)
        registerOptionalAlias(configuration, classLoader, "jakarta.inject.Inject", Autowired.class);
        registerOptionalAlias(configuration, classLoader, "jakarta.inject.Named", NamedInstance.class);
        registerOptionalAlias(configuration, classLoader, "javax.inject.Inject", Autowired.class);
        registerOptionalAlias(configuration, classLoader, "javax.inject.Named", NamedInstance.class);

        for (DependencyResolver dependencyResolver : dependencyResolvers) {
            configuration.instantiations().addDependencyResolver(dependencyResolver);
        }

        for (ServiceDetailsCreated serviceScannedCallback : serviceScannedCallbacks) {
            configuration.scanning().addServiceDetailsCreatedCallback(serviceScannedCallback);
        }

        if (customizer != null) {
            customizer.accept(configuration);
        }

        return configuration.build();
    }

    @SuppressWarnings("unchecked")
    private static void registerOptionalAlias(MagicConfiguration configuration,
                                              ClassLoader classLoader,
                                              String externalAnnotationClassName,
                                              Class<? extends Annotation> targetIocAnnotation) {
        try {
            final Class<?> loaded = Class.forName(externalAnnotationClassName, false, classLoader);
            if (loaded.isAnnotation()) {
                configuration.scanning().addAnnotationAlias(
                        (Class<? extends Annotation>) loaded,
                        targetIocAnnotation
                );
            }
        } catch (ClassNotFoundException ignored) {
        }
    }
}
