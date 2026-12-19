package com.cyecize.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class HttpRequestImpl implements HttpRequest {

    private String method;

    private String requestURL;

    private String rawRequestTarget;

    private String protocol = Constants.SERVER_HTTP_VERSION;

    private HttpSession session;

    private long contentLength;

    private byte[] rawBodyBytes = new byte[0];

    private String remoteAddress;

    private final List<MultipartFile> multipartFiles;

    private final Map<String, String> headers;

    private final Map<String, List<String>> headerValues;

    private final Map<String, String> queryParameters;

    private final Map<String, String> bodyParameters;

    private final Map<String, List<String>> bodyParametersAsList;

    private final Map<String, HttpCookie> cookies;

    public HttpRequestImpl() {
        this.multipartFiles = new ArrayList<>();
        this.headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        this.headerValues = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        this.queryParameters = new HashMap<>();
        this.bodyParameters = new HashMap<>();
        this.bodyParametersAsList = new HashMap<>();
        this.cookies = new HashMap<>();
    }

    @Override
    public void setMethod(String method) {
        this.method = method;
    }

    @Override
    public void setRequestURL(String requestUrl) {
        this.requestURL = requestUrl;
    }

    @Override
    public void setRawRequestTarget(String rawRequestTarget) {
        this.rawRequestTarget = rawRequestTarget;
    }

    @Override
    public void setProtocol(String protocol) {
        this.protocol = protocol != null ? protocol : Constants.SERVER_HTTP_VERSION;
    }

    @Override
    public void setContentLength(int contentLength) {
        this.contentLength = contentLength;
    }

    @Override
    public void setContentLengthLong(long contentLength) {
        this.contentLength = contentLength;
    }

    @Override
    public void setRawBodyBytes(byte[] rawBodyBytes) {
        this.rawBodyBytes = rawBodyBytes != null ? rawBodyBytes : new byte[0];
    }

    @Override
    public void setRemoteAddress(String address) {
        this.remoteAddress = address;
    }

    @Override
    public void setSession(HttpSession session) {
        this.session = session;
    }

    @Override
    public void addHeader(String header, String value) {
        this.headers.put(header, value);
        final List<String> list = new ArrayList<>(1);
        list.add(value);
        this.headerValues.put(header, list);
    }

    @Override
    public void appendHeader(String header, String value) {
        this.headerValues.computeIfAbsent(header, k -> new ArrayList<>()).add(value);
        if (this.headers.containsKey(header)) {
            final String separator = "Cookie".equalsIgnoreCase(header) ? "; " : ", ";
            this.headers.put(header, this.headers.get(header) + separator + value);
        } else {
            this.headers.put(header, value);
        }
    }

    @Override
    public void addBodyParameter(String parameter, String value) {
        this.bodyParameters.put(parameter, value);

        if (!this.bodyParametersAsList.containsKey(parameter)) {
            this.bodyParametersAsList.put(parameter, new ArrayList<>());
        }

        this.bodyParametersAsList.get(parameter).add(value);
    }

    @Override
    public void addMultipartFile(MultipartFile multipartFile) {
        this.multipartFiles.add(multipartFile);
    }

    @Override
    public boolean isResource() {
        final String url = this.getRequestURL();
        if (url == null || url.isEmpty()) {
            return false;
        }
        final int lastSlash = url.lastIndexOf('/');
        final String lastSegment = lastSlash >= 0 ? url.substring(lastSlash + 1) : url;
        final int lastDot = lastSegment.lastIndexOf('.');
        if (lastDot <= 0 || lastDot >= lastSegment.length() - 1) {
            return false;
        }
        // Only treat as static resource extension if suffix has letters (not numeric versions like v1.0)
        final String ext = lastSegment.substring(lastDot + 1);
        boolean hasLetter = false;
        for (int i = 0; i < ext.length(); i++) {
            final char c = ext.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                return false;
            }
            if (Character.isLetter(c)) {
                hasLetter = true;
            }
        }
        return hasLetter;
    }

    @Override
    public int getContentLength() {
        return (int) Math.min(this.contentLength, Integer.MAX_VALUE);
    }

    @Override
    public long getContentLengthLong() {
        return this.contentLength;
    }

    @Override
    public String getProtocol() {
        return this.protocol;
    }

    @Override
    public String getRawRequestTarget() {
        return this.rawRequestTarget != null ? this.rawRequestTarget : this.requestURL;
    }

    @Override
    public byte[] getRawBodyBytes() {
        return this.rawBodyBytes;
    }

    @Override
    public String getRemoteAddress() {
        return this.remoteAddress;
    }

    @Override
    public String getMethod() {
        return this.method;
    }

    @Override
    public String getRequestURL() {
        return this.requestURL;
    }

    @Override
    public String getHost() {
        return this.getHeaders().getOrDefault("Host", "");
    }

    @Override
    public String getRequestURI() {
        return this.getHost() + this.getRequestURL();
    }

    @Override
    public String getContentType() {
        return this.getHeader("Content-Type");
    }

    @Override
    public String getQueryParam(String paramName) {
        return this.queryParameters.get(paramName);
    }

    @Override
    public String getBodyParam(String paramName) {
        return this.bodyParameters.get(paramName);
    }

    @Override
    public String get(String paramName) {
        String param = this.getQueryParam(paramName);

        if (param == null) {
            param = this.getBodyParam(paramName);
        }

        return param;
    }

    @Override
    public String getHeader(String headerName) {
        return this.headers.get(headerName);
    }

    @Override
    public List<String> getHeaderValues(String headerName) {
        final List<String> values = this.headerValues.get(headerName);
        return values != null ? Collections.unmodifiableList(values) : Collections.emptyList();
    }

    @Override
    public HttpSession getSession() {
        return this.session;
    }

    @Override
    public HttpCookie getCookie(String cookieName) {
        return this.cookies.get(cookieName);
    }

    @Override
    public List<MultipartFile> getMultipartFiles() {
        return this.multipartFiles;
    }

    @Override
    public Map<String, String> getHeaders() {
        return this.headers;
    }

    @Override
    public Map<String, String> getQueryParameters() {
        return this.queryParameters;
    }

    @Override
    public Map<String, String> getBodyParameters() {
        return this.bodyParameters;
    }

    @Override
    public Map<String, List<String>> getBodyParametersAsList() {
        return this.bodyParametersAsList;
    }

    @Override
    public Map<String, HttpCookie> getCookies() {
        return this.cookies;
    }
}
