package com.cyecize.summer.areas.routing.services;

import com.cyecize.http.HttpCookie;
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
import com.cyecize.summer.areas.security.UserDetailsContextHolder;
import com.cyecize.summer.areas.security.annotations.AuthenticationPrincipal;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.areas.startup.context.RequestContext;
import com.cyecize.summer.areas.startup.context.RequestContextHolder;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.areas.validation.annotations.ConvertedBy;
import com.cyecize.summer.areas.validation.annotations.Valid;
import com.cyecize.summer.areas.validation.exceptions.ConstraintValidationException;
import com.cyecize.summer.areas.validation.exceptions.ObjectBindingException;
import com.cyecize.summer.areas.validation.interfaces.BindingResult;
import com.cyecize.summer.areas.validation.interfaces.DataAdapter;
import com.cyecize.summer.areas.validation.services.DataAdapterStorageService;
import com.cyecize.summer.areas.validation.services.ObjectBindingService;
import com.cyecize.summer.areas.validation.services.ObjectValidationService;
import com.cyecize.summer.common.annotations.routing.CookieValue;
import com.cyecize.summer.common.annotations.routing.ExceptionListener;
import com.cyecize.summer.common.annotations.routing.PathVariable;
import com.cyecize.summer.common.annotations.routing.RequestBody;
import com.cyecize.summer.common.annotations.routing.RequestHeader;
import com.cyecize.summer.common.annotations.routing.RequestParam;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.cyecize.summer.constants.GeneralConstants.HTTP_REQUEST_RAW_BODY_PAYLOAD_PARAM;

public class ActionMethodInvokingServiceImpl implements ActionMethodInvokingService {

    private static final String CANNOT_INSTANTIATE_CLASS_FORMAT = "Cannot create an instance of class \"%s\" because it relies on dependencies.";

    private static final String EXCEPTION = "EXCEPTION";

    private static final String NO_DEFAULT_SENTINEL = RequestParam.NO_DEFAULT;

    private final DependencyContainer dependencyContainer;

    private final ObjectBindingService bindingService;

    private final ObjectValidationService validationService;

    private final DataAdapterStorageService dataAdapters;

    private final Map<String, Set<ActionMethod>> actionMethods;

    private final PrimitiveTypeDataResolver dataResolver;

    private final ObjectMapper objectMapper;

    private final boolean spaEnabled;

    private final List<String> spaExcludePrefixes;

    public ActionMethodInvokingServiceImpl(DependencyContainer dependencyContainer, ObjectBindingService bindingService,
                                           ObjectValidationService validationService, DataAdapterStorageService dataAdapters,
                                           Map<String, Set<ActionMethod>> actionMethods) {

        this.dependencyContainer = dependencyContainer;
        this.bindingService = bindingService;
        this.validationService = validationService;
        this.dataAdapters = dataAdapters;
        this.actionMethods = actionMethods;
        this.dataResolver = new PrimitiveTypeDataResolver();
        this.objectMapper = dependencyContainer.getService(ObjectMapper.class);

        final Map<String, Object> serverParams = resolveServerConfigParams(dependencyContainer);
        this.spaEnabled = Boolean.TRUE.equals(serverParams.get("SPA_ENABLED"));
        this.spaExcludePrefixes = parsePrefixes(serverParams.get("SPA_EXCLUDE_PREFIXES"));
    }

    @Override
    public ActionMethod findAction(HttpSoletRequest request) throws HttpNotFoundException {
        final ActionMethod actionMethod = this.findActionMethod(request);

        if (actionMethod == null && !request.isResource()) {
            if (this.shouldPassThroughToSpaFallback(request)) {
                return null;
            }
            throw new HttpNotFoundException(request.getRequestURL());
        }

        return actionMethod;
    }

    private boolean shouldPassThroughToSpaFallback(HttpSoletRequest request) {
        if (!this.spaEnabled) {
            return false;
        }
        final String method = request.getMethod();
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            return false;
        }
        final String url = request.getRelativeRequestURL();
        if (url == null) {
            return false;
        }
        for (String prefix : this.spaExcludePrefixes) {
            if (url.equals(prefix) || url.startsWith(prefix + "/")) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> resolveServerConfigParams(DependencyContainer container) {
        try {
            final com.cyecize.solet.SoletConfig cfg = container.getService(com.cyecize.solet.SoletConfig.class);
            if (cfg == null) {
                return Map.of();
            }
            final Object srvCfg = cfg.getAttribute(com.cyecize.solet.SoletConstants.SOLET_CONFIG_SERVER_CONFIG_SERVICE_KEY);
            if (srvCfg == null) {
                return Map.of();
            }
            final java.lang.reflect.Method m = srvCfg.getClass().getMethod("getConfigParams");
            final Map<String, Object> params = (Map<String, Object>) m.invoke(srvCfg);
            return params != null ? params : Map.of();
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private static List<String> parsePrefixes(Object raw) {
        final String s = raw != null ? raw.toString() : "/api,/ws";
        final List<String> out = new ArrayList<>();
        for (String token : s.split(",")) {
            final String t = token.trim();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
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

            if (parameter.isAnnotationPresent(AuthenticationPrincipal.class)) {
                final UserDetails currentUser = UserDetailsContextHolder.getUserDetails();
                parameterInstances[i] = (currentUser != null && parameter.getType().isAssignableFrom(currentUser.getClass()))
                        ? currentUser
                        : null;
                continue;
            }

            if (parameter.isAnnotationPresent(RequestBody.class)) {
                final Object bodyObj = this.handleRequestBody(parameter, parameter.getAnnotation(RequestBody.class), request);
                if (bodyObj != null && parameter.isAnnotationPresent(Valid.class)) {
                    this.validationService.validateBindingModel(bodyObj, bindingResult);
                }
                this.validationService.validateParameter(parameter, bodyObj, bindingResult);
                parameterInstances[i] = bodyObj;
                continue;
            }

            if (parameter.isAnnotationPresent(RequestHeader.class)) {
                final Object headerVal = this.handleRequestHeader(parameter, parameter.getAnnotation(RequestHeader.class), request);
                this.validationService.validateParameter(parameter, headerVal, bindingResult);
                parameterInstances[i] = headerVal;
                continue;
            }

            if (parameter.isAnnotationPresent(CookieValue.class)) {
                final Object cookieVal = this.handleCookieValue(parameter, parameter.getAnnotation(CookieValue.class), request);
                this.validationService.validateParameter(parameter, cookieVal, bindingResult);
                parameterInstances[i] = cookieVal;
                continue;
            }

            if (parameter.isAnnotationPresent(RequestParam.class)) {
                final Object paramVal = this.handleRequestParam(parameter, parameter.getAnnotation(RequestParam.class), request);
                this.validationService.validateParameter(parameter, paramVal, bindingResult);
                parameterInstances[i] = paramVal;
                continue;
            }

            if (parameter.isAnnotationPresent(PathVariable.class)) {
                final PathVariable pv = parameter.getAnnotation(PathVariable.class);
                final String key = pv.value().isEmpty() ? parameter.getName() : pv.value();
                final Object pvVal = pathVariables.containsKey(key) ? pathVariables.get(key) : pathVariables.get(parameter.getName());
                this.validationService.validateParameter(parameter, pvVal, bindingResult);
                parameterInstances[i] = pvVal;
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

    private Object handleRequestBody(Parameter parameter, RequestBody requestBody, HttpSoletRequest request) {
        String rawPayload = request.getBodyParam(HTTP_REQUEST_RAW_BODY_PAYLOAD_PARAM);
        if ((rawPayload == null || rawPayload.isEmpty()) && request.getRawBodyBytes() != null && request.getRawBodyBytes().length > 0) {
            if (parameter.getType() == byte[].class) {
                return request.getRawBodyBytes();
            }
            rawPayload = new String(request.getRawBodyBytes(), StandardCharsets.UTF_8);
        }

        if (parameter.getType() == byte[].class) {
            final byte[] bytes = request.getRawBodyBytes();
            if ((bytes == null || bytes.length == 0) && requestBody.required()) {
                throw new ObjectBindingException("Required request body is missing.");
            }
            return bytes != null ? bytes : new byte[0];
        }

        if (rawPayload == null || rawPayload.isBlank()) {
            if (requestBody.required()) {
                throw new ObjectBindingException("Required request body is missing.");
            }
            return null;
        }

        if (parameter.getType() == String.class) {
            return rawPayload;
        }

        try {
            final JavaType targetType = this.objectMapper.constructType(parameter.getParameterizedType());
            return this.objectMapper.readValue(rawPayload, targetType);
        } catch (Exception ex) {
            throw new ObjectBindingException(
                    "Could not deserialize @RequestBody into " + parameter.getParameterizedType().getTypeName(),
                    ex
            );
        }
    }

    private Object handleRequestHeader(Parameter parameter, RequestHeader annotation, HttpSoletRequest request) {
        final String headerName = annotation.value().isEmpty() ? parameter.getName() : annotation.value();
        String raw = request.getHeader(headerName);
        if (raw == null && !NO_DEFAULT_SENTINEL.equals(annotation.defaultValue())) {
            raw = annotation.defaultValue();
        }
        if (raw == null) {
            if (annotation.required()) {
                throw new UnsatisfiedRequestParamException("Missing required header: " + headerName);
            }
            return this.dataResolver.defaultValue(parameter.getType());
        }
        return this.dataResolver.resolve(parameter.getType(), raw);
    }

    private Object handleCookieValue(Parameter parameter, CookieValue annotation, HttpSoletRequest request) {
        final String cookieName = annotation.value().isEmpty() ? parameter.getName() : annotation.value();
        final HttpCookie cookie = request.getCookie(cookieName);
        String raw = cookie != null ? cookie.getValue() : null;
        if (raw == null && !NO_DEFAULT_SENTINEL.equals(annotation.defaultValue())) {
            raw = annotation.defaultValue();
        }
        if (raw == null) {
            if (annotation.required()) {
                throw new UnsatisfiedRequestParamException("Missing required cookie: " + cookieName);
            }
            return this.dataResolver.defaultValue(parameter.getType());
        }
        return this.dataResolver.resolve(parameter.getType(), raw);
    }

    private Object handleRequestParam(Parameter parameter, RequestParam requestParam, HttpSoletRequest request) {
        final String paramName = requestParam.value().isEmpty() ? parameter.getName() : requestParam.value();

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
        } else if (!NO_DEFAULT_SENTINEL.equals(requestParam.defaultValue())) {
            resultValue = this.dataResolver.resolve(parameter.getType(), requestParam.defaultValue());
        }

        if (resultValue == null) {
            if (requestParam.required()) {
                throw new UnsatisfiedRequestParamException(paramName);
            } else {
                return this.dataResolver.defaultValue(parameter.getType());
            }
        }

        return resultValue;
    }

    private Map<String, Object> getPathVariables(ActionMethod actionMethod, HttpSoletRequest request) {
        final Map<String, Object> pathVariables = new HashMap<>();
        final Pattern routePattern = actionMethod.getCompiledPattern() != null
                ? actionMethod.getCompiledPattern()
                : Pattern.compile(actionMethod.getPattern());
        final Matcher routeMatcher = routePattern.matcher(request.getRelativeRequestURL());
        routeMatcher.find();

        for (Parameter param : actionMethod.getMethod().getParameters()) {
            if (param.isAnnotationPresent(PathVariable.class)) {
                final PathVariable pathVariable = param.getAnnotation(PathVariable.class);

                final String pathParamName = pathVariable.value().isEmpty() ? param.getName() : pathVariable.value();
                final String groupName = actionMethod.resolveGroupName(pathParamName);
                final String paramValue = routeMatcher.group(groupName);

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

                pathVariables.put(pathParamName, pathVariableValue);
                pathVariables.put(param.getName(), pathVariableValue);
            }
        }

        return pathVariables;
    }

    private ActionMethod findActionMethod(HttpSoletRequest request) {
        final String method = request.getMethod().toUpperCase();
        final String relativeUrl = request.getRelativeRequestURL();

        ActionMethod matched = this.matchForHttpMethod(method, relativeUrl);
        if (matched == null && "HEAD".equals(method)) {
            // RFC 9110 §9.3.2: HEAD automatically falls back to GET routes (body suppressed by writer)
            matched = this.matchForHttpMethod("GET", relativeUrl);
        }
        return matched;
    }

    private ActionMethod matchForHttpMethod(String method, String relativeUrl) {
        final Set<ActionMethod> candidates = this.actionMethods.get(method);
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        for (ActionMethod action : candidates) {
            final Pattern compiled = action.getCompiledPattern();
            if (compiled != null ? compiled.matcher(relativeUrl).matches() : Pattern.matches(action.getPattern(), relativeUrl)) {
                return action;
            }
        }
        return null;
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
