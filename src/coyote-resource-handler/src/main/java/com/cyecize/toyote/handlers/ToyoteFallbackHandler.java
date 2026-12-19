package com.cyecize.toyote.handlers;

import com.cyecize.http.Http1ResponseWriter;
import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpResponse;
import com.cyecize.http.HttpStatus;
import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.api.RequestHandler;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.ResourceAccessGuardRegistry;
import com.cyecize.javache.api.SharedDataPropertyNames;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.toyote.services.ResourceLocationService;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Last handler in the chain. When {@code SPA_ENABLED} is {@code true}, serves the configured
 * SPA {@code index.html} fallback for unmatched non-API, non-asset {@code GET}/{@code HEAD} routes
 * (eliminating the need for custom Angular/React error-controller workarounds).
 * Otherwise writes a standard {@code 404 Not Found} response.
 */
@Service
public class ToyoteFallbackHandler implements RequestHandler {

    private final JavacheConfigService configService;

    private final ResourceLocationService resourceLocationService;

    private final ToyoteResourceHandler resourceHandler;

    private boolean spaEnabled = false;

    private String spaIndexFile = "/index.html";

    private List<String> spaExcludePrefixes = List.of("/api", "/ws");

    @Autowired
    public ToyoteFallbackHandler(JavacheConfigService configService,
                                 ResourceLocationService resourceLocationService,
                                 ToyoteResourceHandler resourceHandler) {
        this.configService = configService;
        this.resourceLocationService = resourceLocationService;
        this.resourceHandler = resourceHandler;
    }

    @Override
    public void init() {
        if (this.configService == null) {
            return;
        }
        final Object enabled = this.configService.getConfigParam(JavacheConfigValue.SPA_ENABLED);
        this.spaEnabled = Boolean.TRUE.equals(enabled);

        final String indexCfg = this.configService.getConfigParamString(JavacheConfigValue.SPA_INDEX_FILE);
        if (indexCfg != null && !indexCfg.isBlank()) {
            this.spaIndexFile = indexCfg.trim();
        }

        final String excludeCfg = this.configService.getConfigParamString(JavacheConfigValue.SPA_EXCLUDE_PREFIXES);
        if (excludeCfg != null) {
            final List<String> prefixes = new ArrayList<>();
            for (String p : excludeCfg.split(",")) {
                final String trimmed = p.trim();
                if (!trimmed.isEmpty()) {
                    prefixes.add(trimmed);
                }
            }
            this.spaExcludePrefixes = prefixes;
        }
    }

    @Override
    public boolean handleRequest(InputStream inputStream, OutputStream outputStream, RequestHandlerSharedData sharedData)
            throws IOException {
        final HttpRequest request = sharedData.getObject(SharedDataPropertyNames.HTTP_REQUEST, HttpRequest.class);
        final HttpResponse response = sharedData.getObject(SharedDataPropertyNames.HTTP_RESPONSE, HttpResponse.class);

        if (this.spaEnabled && request != null && this.shouldServeSpaFallback(request)) {
            final File spaIndex = this.resourceLocationService.locateSpaIndex(request.getRequestURL(), this.spaIndexFile);
            if (spaIndex != null) {
                if (!ResourceAccessGuardRegistry.checkAccess(request, response, outputStream, sharedData)) {
                    return true;
                }
                this.resourceHandler.serveFile(request, response, spaIndex, outputStream);
                return true;
            }
        }

        response.setStatusCode(HttpStatus.NOT_FOUND);
        response.setContent("The resource you are looking for could not be found!");

        Http1ResponseWriter.INSTANCE.writeResponse(request, response, outputStream);

        return true;
    }

    private boolean shouldServeSpaFallback(HttpRequest request) {
        final String method = request.getMethod();
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            return false;
        }
        final String url = request.getRequestURL();
        if (url == null) {
            return false;
        }
        // Missing static asset files (e.g. /chunk.js, /logo.png) must return real 404, not index.html
        if (request.isResource()) {
            return false;
        }
        for (String prefix : this.spaExcludePrefixes) {
            if (url.equals(prefix) || url.startsWith(prefix + "/")) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int order() {
        return Integer.MAX_VALUE;
    }
}
