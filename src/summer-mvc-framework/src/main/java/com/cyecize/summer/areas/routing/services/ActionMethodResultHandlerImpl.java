package com.cyecize.summer.areas.routing.services;

import com.cyecize.http.HttpStatus;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.routing.exceptions.ActionInvocationException;
import com.cyecize.summer.areas.routing.exceptions.ViewNotFoundException;
import com.cyecize.summer.areas.routing.models.ActionInvokeResult;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.areas.template.exceptions.EmptyViewException;
import com.cyecize.summer.areas.template.services.TemplateRenderingService;
import com.cyecize.summer.common.models.FileResponse;
import com.cyecize.summer.common.models.JsonResponse;
import com.cyecize.summer.common.models.Model;
import com.cyecize.summer.common.models.ModelAndView;
import com.cyecize.summer.common.models.ResponseEntity;
import com.cyecize.summer.constants.ContentTypes;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Locale;
import java.util.Map;

import static com.cyecize.summer.constants.RoutingConstants.ACTION_REDIRECT_ABSOLUTE_ROUTE_STARTING_CHAR;
import static com.cyecize.summer.constants.RoutingConstants.ACTION_RETURN_DELIMITER;
import static com.cyecize.summer.constants.RoutingConstants.ACTION_RETURN_REDIRECT;
import static com.cyecize.summer.constants.RoutingConstants.ACTION_RETURN_TEMPLATE;
import static com.cyecize.summer.constants.RoutingConstants.MODEL_VIEW_NAME_KEY;

public class ActionMethodResultHandlerImpl implements ActionMethodResultHandler {

    private static final String VIEW_EMPTY_MSG = "There is no specified view";

    private static final String CONTENT_TYPE_HEADER = "Content-Type";

    private final ObjectMapper objectMapper;

    private final DependencyContainer dependencyContainer;

    private final TemplateRenderingService renderingService;

    public ActionMethodResultHandlerImpl(DependencyContainer dependencyContainer,
                                         TemplateRenderingService renderingService) {
        this.dependencyContainer = dependencyContainer;
        this.renderingService = renderingService;
        this.objectMapper = dependencyContainer.getService(ObjectMapper.class);
    }

    @Override
    public void handleActionResult(ActionInvokeResult result) {
        final HttpSoletResponse response = this.dependencyContainer.getService(HttpSoletResponse.class);

        if (!response.getHeaders().containsKey(CONTENT_TYPE_HEADER) && result.getContentType() != null) {
            response.addHeader(CONTENT_TYPE_HEADER, result.getContentType());
        }

        this.executeSuitableMethod(result, response);
        if (response.getStatusCode() == null) {
            response.setStatusCode(HttpStatus.OK);
        }
    }

    private void executeSuitableMethod(ActionInvokeResult result, HttpSoletResponse response) {
        final Object methodInvokeResult = result.getInvocationResult();
        if (methodInvokeResult == null) {
            this.handleNullResponse(response);
            return;
        }

        try {
            if (methodInvokeResult instanceof FileResponse fileResponse) {
                FileResponseWriter.write(fileResponse, this.dependencyContainer.getService(HttpSoletRequest.class), response);
            } else if (methodInvokeResult instanceof ResponseEntity<?> responseEntity) {
                this.handleResponseEntity(responseEntity, result, response);
            } else if (methodInvokeResult instanceof JsonResponse jsonResponse) {
                this.handleJsonResponse(jsonResponse, response);
            } else if (methodInvokeResult instanceof ModelAndView modelAndView) {
                this.handleModelAndViewResponse(modelAndView, result, response);
            } else if (methodInvokeResult instanceof Model model) {
                this.handleModelResponse(model, result, response);
            } else if (methodInvokeResult instanceof byte[] rawBytes) {
                response.setContent(rawBytes);
            } else if (methodInvokeResult instanceof String str) {
                if (result.getActionMethod() != null && result.getActionMethod().isRestController()) {
                    this.handleRestStringResponse(str, response);
                } else {
                    this.handleStringResponse(str, result, response);
                }
            } else {
                this.handleOtherResponse(methodInvokeResult, response);
            }
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ActionInvocationException(ex.getMessage(), ex);
        }
    }

    private void handleResponseEntity(ResponseEntity<?> entity, ActionInvokeResult result, HttpSoletResponse response)
            throws Exception {
        response.setStatusCode(entity.getStatus());
        for (Map.Entry<String, String> header : entity.getHeaders().entrySet()) {
            response.addHeader(header.getKey(), header.getValue());
        }

        final Object body = entity.getBody();
        if (body == null) {
            response.setContent(new byte[0]);
            return;
        }

        if (body instanceof FileResponse fileResponse) {
            FileResponseWriter.write(fileResponse, this.dependencyContainer.getService(HttpSoletRequest.class), response);
        } else if (body instanceof byte[] rawBytes) {
            response.setContent(rawBytes);
        } else if (body instanceof String str) {
            if (!entity.getHeaders().containsKey(CONTENT_TYPE_HEADER)) {
                final String currentCt = response.getHeaders().get(CONTENT_TYPE_HEADER);
                if (currentCt == null || ContentTypes.TEXT_HTML.equalsIgnoreCase(currentCt)) {
                    response.addHeader(CONTENT_TYPE_HEADER, ContentTypes.TEXT_PLAIN);
                }
            }
            response.setContent(str);
        } else if (body instanceof JsonResponse jsonResponse) {
            response.addHeader(CONTENT_TYPE_HEADER, ContentTypes.APPLICATION_JSON);
            this.writeJson(jsonResponse, response);
        } else if (body instanceof ModelAndView mav) {
            this.handleModelAndViewResponse(mav, result, response);
        } else if (body instanceof Model model) {
            this.handleModelResponse(model, result, response);
        } else {
            this.handleOtherResponse(body, response);
        }
    }

    private void handleRestStringResponse(String str, HttpSoletResponse response) {
        final String ct = response.getHeaders().get(CONTENT_TYPE_HEADER);
        if (ct == null || ContentTypes.TEXT_HTML.equalsIgnoreCase(ct)) {
            response.addHeader(CONTENT_TYPE_HEADER, ContentTypes.TEXT_PLAIN);
        }
        response.setContent(str);
    }

    private void handleOtherResponse(Object payload, HttpSoletResponse response) {
        final String existingCt = response.getHeaders().get(CONTENT_TYPE_HEADER);
        if (existingCt == null || ContentTypes.TEXT_HTML.equalsIgnoreCase(existingCt)) {
            response.addHeader(CONTENT_TYPE_HEADER, ContentTypes.APPLICATION_JSON);
        }
        this.writeJson(payload, response);
    }

    private void writeJson(Object payload, HttpSoletResponse response) {
        try {
            response.setContent(this.objectMapper.writeValueAsString(payload));
        } catch (JsonProcessingException e) {
            throw new ActionInvocationException("Error while converting response to JSON.", e);
        }
    }

    private void handleJsonResponse(JsonResponse result, HttpSoletResponse response) {
        if (result.getStatusCode() != null) {
            response.setStatusCode(result.getStatusCode());
        }

        response.addHeader(CONTENT_TYPE_HEADER, ContentTypes.APPLICATION_JSON);
        this.writeJson(result, response);
    }

    private void handleModelAndViewResponse(ModelAndView result, ActionInvokeResult invokeResult, HttpSoletResponse response)
            throws EmptyViewException, ViewNotFoundException {
        final Model model = this.dependencyContainer.getService(Model.class);
        if (result.getStatus() != null) {
            response.setStatusCode(result.getStatus());
        }

        result.getAttributes().forEach(model::addAttribute);
        model.addAttribute(MODEL_VIEW_NAME_KEY, result.getView());
        this.handleModelResponse(model, invokeResult, response);
    }

    private void handleModelResponse(Model result, ActionInvokeResult invokeResult, HttpSoletResponse response)
            throws EmptyViewException, ViewNotFoundException {
        final Object viewName = result.getAttribute(MODEL_VIEW_NAME_KEY);
        if (viewName == null) {
            throw new EmptyViewException(VIEW_EMPTY_MSG);
        }

        final String redirectPrefix = ACTION_RETURN_REDIRECT + ACTION_RETURN_DELIMITER;
        if (viewName.toString().startsWith(redirectPrefix)) {
            this.handleRedirectResponse(
                    viewName.toString().substring(redirectPrefix.length()).trim(),
                    this.dependencyContainer.getService(HttpSoletRequest.class),
                    invokeResult,
                    response
            );
            return;
        }

        this.handleViewResponse(viewName.toString(), result, response);
    }

    private void handleStringResponse(String result, ActionInvokeResult invokeResult, HttpSoletResponse response)
            throws ViewNotFoundException {
        final String delimiter = ACTION_RETURN_DELIMITER;

        if (result.startsWith(ACTION_RETURN_TEMPLATE + delimiter)) {
            this.handleViewResponse(
                    result.substring((ACTION_RETURN_TEMPLATE + delimiter).length()).trim(),
                    this.dependencyContainer.getService(Model.class),
                    response
            );

        } else if (result.startsWith(ACTION_RETURN_REDIRECT + delimiter)) {
            this.handleRedirectResponse(
                    result.substring((ACTION_RETURN_REDIRECT + delimiter).length()).trim(),
                    this.dependencyContainer.getService(HttpSoletRequest.class),
                    invokeResult,
                    response
            );

        } else {
            response.setContent(result);
        }
    }

    private void handleNullResponse(HttpSoletResponse response) {
        if (response.getContent() == null) {
            response.setContent("");
        }
    }

    private void handleViewResponse(String view, Model model, HttpSoletResponse response) throws ViewNotFoundException {
        response.setContent(this.renderingService.render(view, model));
    }

    private void handleRedirectResponse(String location, HttpSoletRequest request,
                                        ActionInvokeResult invokeResult, HttpSoletResponse response) {
        final String lower = location.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            response.sendRedirect(location);
            return;
        }

        if (!location.startsWith(ACTION_REDIRECT_ABSOLUTE_ROUTE_STARTING_CHAR)) {
            location = invokeResult.getActionMethod().getBaseRoute() + ACTION_REDIRECT_ABSOLUTE_ROUTE_STARTING_CHAR + location;
        }

        response.sendRedirect(request.getContextPath() + location);
    }
}
