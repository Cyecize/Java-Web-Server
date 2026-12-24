package com.cyecize.summer.areas.security.confighandlers;

import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.summer.areas.security.interfaces.SecurityConfigHandler;
import com.cyecize.summer.areas.security.models.SecurityConfig;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class RedirectToLoginUrlHandler implements SecurityConfigHandler {
    @Override
    public void handle(HttpSoletRequest request, HttpSoletResponse response, SecurityConfig config) {
        final String relativeUrl = request.getRelativeRequestURL() != null ? request.getRelativeRequestURL() : "/";
        final String encodedCallback = URLEncoder.encode(relativeUrl, StandardCharsets.UTF_8);
        response.sendRedirect(
                request.getContextPath() + config.getLoginURL() + "?callback=" + encodedCallback
        );
    }
}
