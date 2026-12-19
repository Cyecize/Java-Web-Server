package com.cyecize.summer.areas.routing.services;

import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.summer.areas.routing.models.ActionMethod;
import com.cyecize.summer.areas.routing.models.annotationModels.ActionAnnotationHandlerContainer;
import com.cyecize.summer.areas.routing.models.annotationModels.AnnotationExtractedValue;
import com.cyecize.summer.areas.routing.utils.PathFormatter;
import com.cyecize.summer.common.annotations.RestController;
import com.cyecize.summer.common.annotations.routing.DeleteMapping;
import com.cyecize.summer.common.annotations.routing.ExceptionListener;
import com.cyecize.summer.common.annotations.routing.GetMapping;
import com.cyecize.summer.common.annotations.routing.HttpMethod;
import com.cyecize.summer.common.annotations.routing.PatchMapping;
import com.cyecize.summer.common.annotations.routing.PostMapping;
import com.cyecize.summer.common.annotations.routing.PutMapping;
import com.cyecize.summer.common.annotations.routing.RequestMapping;
import com.cyecize.summer.constants.ContentTypes;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public class ActionMethodScanningServiceImpl implements ActionMethodScanningService {

    private static final String EXCEPTION = "EXCEPTION";

    private static final List<ActionAnnotationHandlerContainer> METHOD_ANNOTATION_HANDLERS = new ArrayList<>();

    static {
        METHOD_ANNOTATION_HANDLERS.add(new ActionAnnotationHandlerContainer<>(GetMapping.class,
                annotation -> new AnnotationExtractedValue(
                        List.of(HttpMethod.GET.name()),
                        annotation.produces(),
                        annotation.value()
                )
        ));

        METHOD_ANNOTATION_HANDLERS.add(new ActionAnnotationHandlerContainer<>(PostMapping.class,
                annotation -> new AnnotationExtractedValue(
                        List.of(HttpMethod.POST.name()),
                        annotation.produces(), annotation.value()
                )
        ));

        METHOD_ANNOTATION_HANDLERS.add(new ActionAnnotationHandlerContainer<>(PutMapping.class,
                annotation -> new AnnotationExtractedValue(
                        List.of(HttpMethod.PUT.name()),
                        annotation.produces(), annotation.value()
                )
        ));

        METHOD_ANNOTATION_HANDLERS.add(new ActionAnnotationHandlerContainer<>(PatchMapping.class,
                annotation -> new AnnotationExtractedValue(
                        List.of(HttpMethod.PATCH.name()),
                        annotation.produces(), annotation.value()
                )
        ));

        METHOD_ANNOTATION_HANDLERS.add(new ActionAnnotationHandlerContainer<>(DeleteMapping.class,
                annotation -> new AnnotationExtractedValue(
                        List.of(HttpMethod.DELETE.name()),
                        annotation.produces(), annotation.value()
                )
        ));

        METHOD_ANNOTATION_HANDLERS.add(new ActionAnnotationHandlerContainer<>(ExceptionListener.class,
                annotation -> new AnnotationExtractedValue(
                        List.of(EXCEPTION),
                        annotation.produces(),
                        UUID.randomUUID().toString()
                )
        ));

        METHOD_ANNOTATION_HANDLERS.add(new ActionAnnotationHandlerContainer<>(RequestMapping.class,
                annotation -> new AnnotationExtractedValue(
                        Arrays.stream(annotation.methods()).map(Enum::name).collect(Collectors.toList()),
                        annotation.produces(),
                        annotation.value()
                )
        ));
    }

    private final PathFormatter pathFormatter;

    private final Map<String, Set<ActionMethod>> actionsByHttpMethod;

    public ActionMethodScanningServiceImpl(PathFormatter pathFormatter) {
        this.pathFormatter = pathFormatter;
        this.actionsByHttpMethod = new HashMap<>();
        this.actionsByHttpMethod.put(EXCEPTION, new HashSet<>());
        Arrays.stream(HttpMethod.values()).forEach(m -> this.actionsByHttpMethod.put(m.name(), new HashSet<>()));
    }

    @Override
    public Map<String, Set<ActionMethod>> findActionMethods(Collection<ServiceDetails> controllers) {
        for (ServiceDetails controller : controllers) {
            this.loadActionMethodsFromController(controller);
        }

        this.orderExceptionsByHierarchy();
        Arrays.stream(HttpMethod.values()).forEach(m -> this.orderActionMethods(m.name()));

        return this.actionsByHttpMethod;
    }

    private void loadActionMethodsFromController(ServiceDetails controller) {
        final Class<?> controllerClass = controller.getServiceType();
        final boolean isRestController = controllerClass.isAnnotationPresent(RestController.class);

        String baseRoute = "";
        String baseContentType = isRestController ? ContentTypes.APPLICATION_JSON : ContentTypes.NONE;

        if (controllerClass.isAnnotationPresent(RequestMapping.class)) {
            final RequestMapping annotation = controllerClass.getAnnotation(RequestMapping.class);
            baseRoute = annotation.value();
            if (!ContentTypes.NONE.equals(annotation.produces())) {
                baseContentType = annotation.produces();
            }
        }

        for (Method method : collectControllerMethods(controllerClass)) {
            method.setAccessible(true);

            final AnnotationExtractedValue annotationExtractedValue = this.findRoutingAnnotation(method);

            if (annotationExtractedValue != null) {
                final PathFormatter.FormattedPath formatted = this.pathFormatter.parsePath(
                        baseRoute + annotationExtractedValue.getPattern()
                );

                String contentType = ContentTypes.NONE.equals(annotationExtractedValue.getContentType())
                        ? baseContentType
                        : annotationExtractedValue.getContentType();

                if (ContentTypes.NONE.equals(contentType)) {
                    contentType = ContentTypes.TEXT_HTML;
                }

                final ActionMethod actionMethod = new ActionMethod(
                        formatted.regex(),
                        formatted.variableToGroupName(),
                        formatted.hasWildcard(),
                        baseRoute,
                        method,
                        contentType,
                        controller
                );

                for (String httpMethod : annotationExtractedValue.getHttpMethods()) {
                    this.actionsByHttpMethod.get(httpMethod).add(actionMethod);
                }
            }
        }
    }

    /**
     * Collects declared methods from the controller class and all non-Object superclasses,
     * preserving subclass overrides cleanly.
     */
    private static List<Method> collectControllerMethods(Class<?> controllerClass) {
        final List<Method> methods = new ArrayList<>();
        final Set<String> seenSignatures = new HashSet<>();
        Class<?> current = controllerClass;
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.isBridge() || method.isSynthetic()) {
                    continue;
                }
                final String signature = method.getName() + Arrays.toString(method.getParameterTypes());
                if (seenSignatures.add(signature)) {
                    methods.add(method);
                }
            }
            current = current.getSuperclass();
        }
        return methods;
    }

    @SuppressWarnings("unchecked")
    private AnnotationExtractedValue findRoutingAnnotation(Method method) {
        for (ActionAnnotationHandlerContainer methodAnnotationHandler : METHOD_ANNOTATION_HANDLERS) {
            final Class<? extends Annotation> annotationType = methodAnnotationHandler.getAnnotationType();

            if (method.isAnnotationPresent(annotationType)) {
                return methodAnnotationHandler.getAnnotationValue(method.getAnnotation(annotationType));
            }
        }

        return null;
    }

    private void orderExceptionsByHierarchy() {
        this.actionsByHttpMethod.put(
                EXCEPTION,
                this.actionsByHttpMethod.get(EXCEPTION)
                        .stream()
                        .sorted(ActionMethod::compareTo)
                        .collect(Collectors.toCollection(LinkedHashSet::new))
        );
    }

    /**
     * Orders routes from most specific to least specific:
     * 1. Non-wildcard routes before wildcard ({@code {*var}} or {@code .+}) routes.
     * 2. Static literal routes before path-variable routes (fewer variables first).
     * 3. Deterministic alphabetical tie-breaker.
     */
    private void orderActionMethods(String method) {
        this.actionsByHttpMethod.put(method, this.actionsByHttpMethod.get(method).stream().sorted((m1, m2) -> {
            final boolean m1Wild = m1.isWildcard() || m1.getPattern().contains(".+") || m1.getPattern().contains(".*");
            final boolean m2Wild = m2.isWildcard() || m2.getPattern().contains(".+") || m2.getPattern().contains(".*");
            if (m1Wild != m2Wild) {
                return m1Wild ? 1 : -1;
            }

            final int varCmp = Integer.compare(m1.getPathVariableCount(), m2.getPathVariableCount());
            if (varCmp != 0) {
                return varCmp;
            }

            return m1.getPattern().compareTo(m2.getPattern());
        }).collect(Collectors.toCollection(LinkedHashSet::new)));
    }
}
