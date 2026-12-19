package com.cyecize.summer.areas.routing.services;

import com.cyecize.ioc.annotations.Qualifier;
import com.cyecize.ioc.utils.AliasFinder;
import com.cyecize.ioc.utils.AnnotationUtils;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.summer.areas.routing.exceptions.ActionInvocationException;
import com.cyecize.summer.areas.routing.exceptions.HttpNotFoundException;
import com.cyecize.summer.areas.routing.exceptions.UnsatisfiedPathVariableParamException;
import com.cyecize.summer.areas.routing.exceptions.UnsatisfiedRequestParamException;
import com.cyecize.summer.areas.routing.models.ActionInvokeResult;
import com.cyecize.summer.areas.routing.models.ActionMethod;
import com.cyecize.summer.areas.routing.utils.PrimitiveTypeDataResolver;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.areas.validation.annotations.ConvertedBy;
import com.cyecize.summer.areas.validation.annotations.Valid;
import com.cyecize.summer.areas.validation.exceptions.ConstraintValidationException;
import com.cyecize.summer.areas.validation.interfaces.BindingResult;
import com.cyecize.summer.areas.validation.interfaces.DataAdapter;
import com.cyecize.summer.areas.validation.services.DataAdapterStorageService;
import com.cyecize.summer.areas.validation.services.ObjectBindingService;
import com.cyecize.summer.areas.validation.services.ObjectValidationService;
import com.cyecize.summer.common.annotations.routing.ExceptionListener;
import com.cyecize.summer.common.annotations.routing.PathVariable;
import com.cyecize.summer.common.annotations.routing.RequestParam;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ActionMethodInvokingServiceImpl implements ActionMethodInvokingService {

    private static final String CANNOT_INSTANTIATE_CLASS_FORMAT = "Cannot create an instance of class \"%s\" because it relies on dependencies.";

    private static final String EXCEPTION = "EXCEPTION";

    private final DependencyContainer dependencyContainer;

    private final ObjectBindingService bindingService;

    private final ObjectValidationService validationService;

    private final DataAdapterStorageService dataAdapters;

    private final Map<String, Set<ActionMethod>> actionMethods;

    private final PrimitiveTypeDataResolver dataResolver;

    public ActionMethodInvokingServiceImpl(DependencyContainer dependencyContainer, ObjectBindingService bindingService,
                                           ObjectValidationService validationService, DataAdapterStorageService dataAdapters,
                                           Map<String, Set<ActionMethod>> actionMethods) {

        this.dependencyContainer = dependencyContainer;
        this.bindingService = bindingService;
        this.validationService = validationService;
        this.dataAdapters = dataAdapters;
        this.actionMethods = actionMethods;
        this.dataResolver = new PrimitiveTypeDataResolver();
    }

    @Override
    public ActionMethod findAction(HttpSoletRequest request) throws HttpNotFoundException {
        final ActionMethod actionMethod = this.findActionMethod(request);

        if (actionMethod == null && !request.isResource()) {
            throw new HttpNotFoundException(request.getRequestURL());
        }

        return actionMethod;
    }

    @Override
    public ActionInvokeResult invokeMethod(ActionMethod actionMethod) {
        return this.invokeMethod(actionMethod, this.resolveActiveRequest());
    }

    @Override
    public ActionInvokeResult invokeMethod(ActionMethod actionMethod, HttpSoletRequest request) {
        final Map<String, Object> pathVariables = this.getPathVariables(actionMethod, request);
        final Object methodResult = this.invokeAction(actionMethod, pathVariables, request);

        return new ActionInvokeResult(actionMethod, methodResult, actionMethod.getContentType());
    }

    @Override
    public ActionInvokeResult invokeMethod(Exception ex) {
        return this.invokeMethod(ex, this.resolveActiveRequest());
    }

    @Override
    public ActionInvokeResult invokeMethod(Exception ex, HttpSoletRequest request) {
        final List<Throwable> exceptionStack = this.getExceptionStack(ex);
        exceptionStack.forEach(this.dependencyContainer::addFlashService);

        final ActionMethod actionMethod = this.findActionMethod(exceptionStack);
        if (actionMethod == null) {
            return null;
        }

        final Object methodResult = this.invokeAction(actionMethod, new HashMap<>(), request);

        return new ActionInvokeResult(actionMethod, methodResult, actionMethod.getContentType());
    }

    private HttpSoletRequest resolveActiveRequest() {
        final RequestContext ctx = RequestContextHolder.getContext();
        if (ctx != null && ctx.getRequest() != null) {
            return ctx.getRequest();
        }
        return this.dependencyContainer.getService(HttpSoletRequest.class);
    }

    private Object invokeAction(ActionMethod actionMethod, Map<String, Object> pathVariables, HttpSoletRequest request) {
        final Object controllerInstance = actionMethod.getController().getInstance();

        try {
            final Object[] methodParams = this.getMethodParameters(actionMethod, pathVariables, request);
            actionMethod.getMethod().setAccessible(true);
            return actionMethod.getMethod().invoke(controllerInstance, methodParams);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new ActionInvocationException(e.getMessage(), e.getCause());
        }
    }

    private Object[] getMethodParameters(ActionMethod actionMethod, Map<String, Object> pathVariables, HttpSoletRequest request) {
        final Parameter[] parameters = actionMethod.getMethod().getParameters();
        final Object[] parameterInstances = new Object[parameters.length];

        final BindingResult bindingResult = this.dependencyContainer.getService(BindingResult.class);

        for (int i = 0; i < parameters.length; i++) {
            final Parameter parameter = parameters[i];
            if (parameter.isAnnotationPresent(RequestParam.class)) {
                parameterInstances[i] = this.handleRequestParam(parameter, parameter.getAnnotation(RequestParam.class), request);
                continue;
            }

            if (parameter.isAnnotationPresent(PathVariable.class)) {
                parameterInstances[i] = pathVariables.get(parameter.getName());
                continue;
            }

            if (AliasFinder.isAnnotationPresent(parameter.getAnnotations(), Qualifier.class)) {
                final String qualifier = AnnotationUtils.getAnnotationValue(
                        AliasFinder.getAnnotation(parameter.getAnnotations(), Qualifier.class)
                ).toString();

                parameterInstances[i] = this.dependencyContainer.getService(parameter.getType(), qualifier);
            } else {
                parameterInstances[i] = this.dependencyContainer.getService(parameter.getType());
            }

            if (parameterInstances[i] != null) continue;

            parameterInstances[i] = this.dependencyContainer.getFlashService(parameter.getType());
            if (parameterInstances[i] != null) continue;

            try {
                final Object instanceOfBindingModel = parameter.getType().getConstructor().newInstance();
                this.bindingService.populateBindingModel(instanceOfBindingModel);
                if (parameter.isAnnotationPresent(Valid.class)) {
                    this.validationService.validateBindingModel(
                            instanceOfBindingModel,
                            bindingResult
                    );
                }

                parameterInstances[i] = instanceOfBindingModel;
            } catch (InstantiationException | IllegalAccessException | NoSuchMethodException |
                     InvocationTargetException cause) {
                throw new RuntimeException(String.format(CANNOT_INSTANTIATE_CLASS_FORMAT, parameter.getType().getName()), cause);
            }
        }

        if (bindingResult.hasErrors()
                && !actionMethod.getMethod().isAnnotationPresent(ExceptionListener.class)
                && Arrays.stream(parameters)
                .noneMatch(p -> p.getType().isAssignableFrom(BindingResult.class))) {
            throw new ConstraintValidationException(String.format(
                    "Object validation completed with %d errors",
                    bindingResult.getErrors().size())
            );
        }

        return parameterInstances;
    }

    private Object handleRequestParam(Parameter parameter, RequestParam requestParam, HttpSoletRequest request) {
        final String paramName = requestParam.value();

        Map.Entry<String, String> matchingKeyValuePair = request.getQueryParameters().entrySet().stream()
                .filter(kvp -> kvp.getKey().equals(paramName))
                .findFirst().orElse(null);

        if (matchingKeyValuePair == null && request.getBodyParameters() != null) {
            matchingKeyValuePair = request.getBodyParameters().entrySet().stream()
                    .filter(kvp -> kvp.getKey().equals(paramName))
                    .findFirst().orElse(null);
        }

        Object resultValue = null;

        if (matchingKeyValuePair != null) {
            if (parameter.isAnnotationPresent(ConvertedBy.class)) {
                final DataAdapter<?> dataAdapter = this.dataAdapters
                        .getDataAdapter(parameter.getAnnotation(ConvertedBy.class).value());

                if (dataAdapter != null) {
                    resultValue = dataAdapter.resolve(paramName, request);
                }

            } else {
                resultValue = this.dataResolver.resolve(parameter.getType(), matchingKeyValuePair.getValue());
            }
        }

        if (resultValue == null) {
            if (requestParam.required()) {
                throw new UnsatisfiedRequestParamException(requestParam.value());
            } else {
                return this.dataResolver.defaultValue(parameter.getType());
            }
        }

        return resultValue;
    }

    private Map<String, Object> getPathVariables(ActionMethod actionMethod, HttpSoletRequest request) {
        final Map<String, Object> pathVariables = new HashMap<>();
        final Pattern routePattern = Pattern.compile(actionMethod.getPattern());
        final Matcher routeMatcher = routePattern.matcher(request.getRelativeRequestURL());
        routeMatcher.find();

        for (Parameter param : actionMethod.getMethod().getParameters()) {
            if (param.isAnnotationPresent(PathVariable.class)) {
                final PathVariable pathVariable = param.getAnnotation(PathVariable.class);

                final String pathParamName = pathVariable.value();
                final String paramValue = routeMatcher.group(pathParamName);

                Object pathVariableValue = null;
                if (param.isAnnotationPresent(ConvertedBy.class)) {
                    final DataAdapter<?> dataAdapter = this.dataAdapters.getDataAdapter(
                            param.getAnnotation(ConvertedBy.class).value()
                    );

                    if (dataAdapter != null) {
                        request.addBodyParameter(pathParamName, paramValue);
                        pathVariableValue = dataAdapter.resolve(pathParamName, request);
                    }

                } else {
                    pathVariableValue = this.dataResolver.resolve(param.getType(), paramValue);
                }

                if (pathVariableValue == null && pathVariable.required()) {
                    throw new UnsatisfiedPathVariableParamException(actionMethod, pathVariable);
                }

                pathVariables.put(param.getName(), pathVariableValue);
            }
        }

        return pathVariables;
    }

    private ActionMethod findActionMethod(HttpSoletRequest request) {
        final String method = request.getMethod().toUpperCase();
        if (!this.actionMethods.containsKey(method)) {
            return null;
        }

        return this.actionMethods.get(method).stream()
                .filter(action -> Pattern.matches(action.getPattern(), request.getRelativeRequestURL()))
                .findFirst().orElse(null);
    }

    private ActionMethod findActionMethod(List<Throwable> exceptionStack) {
        if (!this.actionMethods.containsKey(EXCEPTION)) {
            return null;
        }

        for (ActionMethod exMethod : this.actionMethods.get(EXCEPTION)) {
            Class<?> actionExType = exMethod.getMethod().getAnnotation(ExceptionListener.class).value();
            for (Throwable throwable : exceptionStack) {
                if (actionExType.isAssignableFrom(throwable.getClass())) {
                    return exMethod;
                }
            }
        }

        return null;
    }

    private List<Throwable> getExceptionStack(Throwable ex) {
        final List<Throwable> thList = new ArrayList<>();
        if (ex == null) {
            return thList;
        }

        thList.add(ex);
        thList.addAll(this.getExceptionStack(ex.getCause()));

        return thList;
    }
}
