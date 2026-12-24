package com.cyecize.toyote.services;

import com.cyecize.http.HttpCookieImpl;
import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpRequestImpl;
import com.cyecize.http.HttpStatus;
import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.SharedDataPropertyNames;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.toyote.ToyoteConstants;
import com.cyecize.toyote.enums.FormDataParserProvider;
import com.cyecize.toyote.exceptions.CannotParseRequestException;
import com.cyecize.toyote.exceptions.RequestTooBigException;
import com.cyecize.toyote.io.ChunkedInputStream;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class HttpRequestParserImpl implements HttpRequestParser {

    private static final String REQUEST_TOO_BIG_MSG = "Request too big.";
    private static final long DEFAULT_MAX_REQUEST_SIZE = 50L * 1024 * 1024;
    private static final int DEFAULT_MAX_REQUEST_LINE_BYTES = 8192;
    private static final int DEFAULT_MAX_HEADER_BYTES = 16384;
    private static final int DEFAULT_MAX_HEADER_COUNT = 100;
    private static final int DEFAULT_HEADER_READ_TIMEOUT_MS = 10_000;

    private final Map<FormDataParserProvider, FormDataParser> parserByProvider;

    private final LoggingService loggingService;

    private final boolean showRequestLog;

    private final long maxRequestSize;

    private final int maxRequestLineBytes;

    private final int maxHeaderBytes;

    private final int maxHeaderCount;

    private final int headerReadTimeoutMs;

    @Autowired
    public HttpRequestParserImpl(List<FormDataParser> formDataParsers,
                                 LoggingService loggingService,
                                 JavacheConfigService configService) {
        this.loggingService = loggingService;
        this.showRequestLog = getBoolConfig(configService, JavacheConfigValue.SHOW_REQUEST_LOG, false);
        this.maxRequestSize = getLongConfig(configService, JavacheConfigValue.MAX_REQUEST_SIZE, DEFAULT_MAX_REQUEST_SIZE);
        this.maxRequestLineBytes = getIntConfig(configService, JavacheConfigValue.MAX_REQUEST_LINE_BYTES, DEFAULT_MAX_REQUEST_LINE_BYTES);
        this.maxHeaderBytes = getIntConfig(configService, JavacheConfigValue.MAX_HEADER_BYTES, DEFAULT_MAX_HEADER_BYTES);
        this.maxHeaderCount = getIntConfig(configService, JavacheConfigValue.MAX_HEADER_COUNT, DEFAULT_MAX_HEADER_COUNT);
        this.headerReadTimeoutMs = getIntConfig(configService, JavacheConfigValue.HEADER_READ_TIMEOUT_MS, DEFAULT_HEADER_READ_TIMEOUT_MS);

        this.parserByProvider = new EnumMap<>(FormDataParserProvider.class);
        if (formDataParsers != null) {
            for (FormDataParserProvider provider : FormDataParserProvider.values()) {
                for (FormDataParser parser : formDataParsers) {
                    if (provider.getParserType().isAssignableFrom(parser.getClass())) {
                        this.parserByProvider.put(provider, parser);
                        break;
                    }
                }
            }
        }
    }

    @Override
    public HttpRequest parseHttpRequest(InputStream inputStream,
                                        RequestHandlerSharedData sharedData) throws CannotParseRequestException {
        try {
            final HttpRequest request = new HttpRequestImpl();
            final Socket socket = sharedData != null
                    ? sharedData.getObject(SharedDataPropertyNames.CLIENT_CONNECTION, Socket.class)
                    : null;
            if (socket != null && socket.getInetAddress() != null) {
                request.setRemoteAddress(socket.getInetAddress().getHostAddress());
            }

            final InputStream bufferedIn = inputStream instanceof BufferedInputStream
                    ? inputStream
                    : new BufferedInputStream(inputStream, 8192);

            final List<String> metadataLines = this.readMetadataLines(bufferedIn, socket);

            this.parseRequestLine(metadataLines.get(0), request);
            this.parseHeaders(metadataLines, request);
            this.parseCookies(request);
            this.parseBody(bufferedIn, request);

            return request;
        } catch (CannotParseRequestException | RequestTooBigException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new CannotParseRequestException(ex.getMessage(), HttpStatus.BAD_REQUEST, ex);
        }
    }

    private List<String> readMetadataLines(InputStream inputStream, Socket socket) throws IOException {
        final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(this.headerReadTimeoutMs);
        int originalSoTimeout = -1;
        final boolean manageSocketTimeout = socket != null && !socket.isClosed() && socket.isConnected();
        if (manageSocketTimeout) {
            try {
                originalSoTimeout = socket.getSoTimeout();
            } catch (SocketException ignored) {
            }
        }

        try {
            final List<String> lines = new ArrayList<>();
            int totalHeaderBytes = 0;

            while (true) {
                this.applyRemainingHeaderTimeout(socket, manageSocketTimeout, deadlineNanos);
                final boolean isRequestLine = lines.isEmpty();
                final int lineLimit = isRequestLine
                        ? this.maxRequestLineBytes
                        : Math.max(1, this.maxHeaderBytes - totalHeaderBytes);

                final String line = this.readCrlfLine(inputStream, isRequestLine, lineLimit, deadlineNanos);
                if (line == null) {
                    if (lines.isEmpty()) {
                        throw CannotParseRequestException.emptyConnection();
                    }
                    throw new CannotParseRequestException("Unexpected EOF before end of HTTP headers.", HttpStatus.BAD_REQUEST);
                }

                if (line.isEmpty()) {
                    if (lines.isEmpty()) {
                        // RFC 9112 §2.2: ignore at most one leading CRLF only if robust; reject empty request line
                        throw new CannotParseRequestException("Empty HTTP request line.", HttpStatus.BAD_REQUEST);
                    }
                    break;
                }

                if (!isRequestLine) {
                    if (lines.size() > this.maxHeaderCount) {
                        throw new CannotParseRequestException(
                                "Request exceeds maximum header count (" + this.maxHeaderCount + ").",
                                HttpStatus.REQUEST_HEADER_FIELDS_TOO_LARGE
                        );
                    }
                    totalHeaderBytes += line.length() + 2;
                    if (totalHeaderBytes > this.maxHeaderBytes) {
                        throw new CannotParseRequestException(
                                "Request headers exceed maximum size (" + this.maxHeaderBytes + " bytes).",
                                HttpStatus.REQUEST_HEADER_FIELDS_TOO_LARGE
                        );
                    }
                }

                lines.add(line);
            }

            if (this.showRequestLog && this.loggingService != null) {
                this.loggingService.info(String.join("\n", lines));
            }

            return lines;
        } catch (SocketTimeoutException ex) {
            throw new CannotParseRequestException("Timed out reading HTTP request headers.", HttpStatus.REQUEST_TIMEOUT, ex);
        } finally {
            if (manageSocketTimeout && originalSoTimeout >= 0 && !socket.isClosed()) {
                try {
                    socket.setSoTimeout(originalSoTimeout);
                } catch (SocketException ignored) {
                }
            }
        }
    }

    private void applyRemainingHeaderTimeout(Socket socket, boolean manageSocketTimeout, long deadlineNanos)
            throws SocketException {
        final long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
        if (remainingMs <= 0) {
            throw new CannotParseRequestException("Timed out reading HTTP request headers.", HttpStatus.REQUEST_TIMEOUT);
        }
        if (manageSocketTimeout) {
            socket.setSoTimeout((int) Math.min(remainingMs, Integer.MAX_VALUE));
        }
    }

    private String readCrlfLine(InputStream inputStream, boolean isRequestLine, int maxLen, long deadlineNanos)
            throws IOException {
        final StringBuilder line = new StringBuilder();
        int bytesRead = 0;

        while (true) {
            final int b = inputStream.read();
            if (b < 0) {
                if (bytesRead == 0) {
                    return null;
                }
                throw new CannotParseRequestException("Unexpected EOF while reading HTTP line.", HttpStatus.BAD_REQUEST);
            }

            bytesRead++;
            if (System.nanoTime() > deadlineNanos) {
                throw new CannotParseRequestException("Timed out reading HTTP request headers.", HttpStatus.REQUEST_TIMEOUT);
            }

            if (b == '\r') {
                final int next = inputStream.read();
                if (next == '\n') {
                    return line.toString();
                }
                throw new CannotParseRequestException("Malformed CR without LF in HTTP request.", HttpStatus.BAD_REQUEST);
            }

            if (b == '\n') {
                throw new CannotParseRequestException("Bare LF without preceding CR in HTTP request.", HttpStatus.BAD_REQUEST);
            }

            if (line.length() >= maxLen) {
                if (isRequestLine) {
                    throw new CannotParseRequestException("Request line exceeds maximum allowed length.", HttpStatus.URI_TOO_LONG);
                }
                throw new CannotParseRequestException("Request headers exceed maximum allowed size.",
                        HttpStatus.REQUEST_HEADER_FIELDS_TOO_LARGE);
            }

            line.append((char) b);
        }
    }

    private void parseRequestLine(String requestLine, HttpRequest request) {
        final int firstSpace = requestLine.indexOf(' ');
        if (firstSpace <= 0) {
            throw new CannotParseRequestException("Malformed HTTP request line.", HttpStatus.BAD_REQUEST);
        }
        final int secondSpace = requestLine.indexOf(' ', firstSpace + 1);
        if (secondSpace <= firstSpace + 1 || requestLine.indexOf(' ', secondSpace + 1) >= 0) {
            throw new CannotParseRequestException("Malformed HTTP request line.", HttpStatus.BAD_REQUEST);
        }

        final String method = requestLine.substring(0, firstSpace);
        final String rawTarget = requestLine.substring(firstSpace + 1, secondSpace);
        final String httpVersion = requestLine.substring(secondSpace + 1);

        if (!isValidToken(method)) {
            throw new CannotParseRequestException("Invalid HTTP method: " + method, HttpStatus.BAD_REQUEST);
        }

        this.validateHttpVersion(httpVersion);
        request.setMethod(method);
        request.setProtocol(httpVersion);
        request.setRawRequestTarget(rawTarget);

        final int queryStart = rawTarget.indexOf('?');
        final String rawPath = queryStart >= 0 ? rawTarget.substring(0, queryStart) : rawTarget;
        final String rawQuery = queryStart >= 0 ? rawTarget.substring(queryStart + 1) : null;

        final String decodedPath = percentDecodePath(rawPath);
        if (decodedPath.indexOf('\0') >= 0) {
            throw new CannotParseRequestException("NUL byte not allowed in request target.", HttpStatus.BAD_REQUEST);
        }
        request.setRequestURL(normalizeRequestPath(decodedPath));

        if (rawQuery != null && !rawQuery.isEmpty()) {
            this.parseQueryParameters(rawQuery, request);
        }
    }

    private void validateHttpVersion(String httpVersion) {
        if (httpVersion.length() != 8
                || !httpVersion.startsWith("HTTP/")
                || !Character.isDigit(httpVersion.charAt(5))
                || httpVersion.charAt(6) != '.'
                || !Character.isDigit(httpVersion.charAt(7))) {
            throw new CannotParseRequestException("Invalid HTTP version: " + httpVersion, HttpStatus.BAD_REQUEST);
        }
        if (httpVersion.charAt(5) != '1') {
            throw new CannotParseRequestException("Unsupported HTTP version: " + httpVersion,
                    HttpStatus.HTTP_VERSION_NOT_SUPPORTED);
        }
    }

    private void parseQueryParameters(String rawQuery, HttpRequest request) {
        final Map<String, String> queryParameters = request.getQueryParameters();
        final String[] pairs = rawQuery.split("&");
        for (String pair : pairs) {
            if (pair.isEmpty()) {
                continue;
            }
            final int eq = pair.indexOf('=');
            final String key;
            final String value;
            if (eq >= 0) {
                key = formDecode(pair.substring(0, eq));
                value = formDecode(pair.substring(eq + 1));
            } else {
                key = formDecode(pair);
                value = null;
            }
            queryParameters.put(key, value);
        }
    }

    private void parseHeaders(List<String> metadataLines, HttpRequest request) {
        for (int i = 1; i < metadataLines.size(); i++) {
            final String line = metadataLines.get(i);
            if (line.charAt(0) == ' ' || line.charAt(0) == '\t') {
                throw new CannotParseRequestException("Obsolete line folding (obs-fold) is not allowed.", HttpStatus.BAD_REQUEST);
            }
            final int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new CannotParseRequestException("Malformed HTTP header line.", HttpStatus.BAD_REQUEST);
            }

            final String name = line.substring(0, colon);
            if (!isValidToken(name)) {
                throw new CannotParseRequestException("Invalid HTTP header name: " + name, HttpStatus.BAD_REQUEST);
            }
            final String value = trimOws(line.substring(colon + 1));
            request.appendHeader(name, value);
        }

        if ("HTTP/1.1".equals(request.getProtocol())) {
            final List<String> hostHeaders = request.getHeaderValues("Host");
            if (hostHeaders.isEmpty()) {
                throw new CannotParseRequestException("Missing required Host header for HTTP/1.1 request.", HttpStatus.BAD_REQUEST);
            }
            if (hostHeaders.size() > 1) {
                throw new CannotParseRequestException("Multiple Host headers are not allowed.", HttpStatus.BAD_REQUEST);
            }
        }
    }

    private void parseCookies(HttpRequest request) {
        final List<String> cookieHeaders = request.getHeaderValues(ToyoteConstants.COOKIE_HEADER_NAME);
        if (cookieHeaders.isEmpty()) {
            return;
        }

        for (String headerVal : cookieHeaders) {
            if (headerVal == null || headerVal.isEmpty()) {
                continue;
            }
            final String[] parts = headerVal.split(";");
            for (String part : parts) {
                final String trimmed = trimOws(part);
                if (trimmed.isEmpty()) {
                    continue;
                }
                final int eq = trimmed.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                final String name = trimOws(trimmed.substring(0, eq));
                String value = trimOws(trimmed.substring(eq + 1));
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                if (!name.isEmpty()) {
                    try {
                        request.getCookies().put(name, new HttpCookieImpl(name, value));
                    } catch (IllegalArgumentException ignored) {
                        // Skip syntactically invalid client cookie tokens rather than aborting the request
                    }
                }
            }
        }
    }

    private void parseBody(InputStream inputStream, HttpRequest request) throws IOException {
        final List<String> transferEncodingValues = request.getHeaderValues("Transfer-Encoding");
        final List<String> contentLengthValues = request.getHeaderValues(ToyoteConstants.CONTENT_LENGTH);

        if (!transferEncodingValues.isEmpty() && !contentLengthValues.isEmpty()) {
            throw new CannotParseRequestException(
                    "Request must not contain both Transfer-Encoding and Content-Length headers.",
                    HttpStatus.BAD_REQUEST
            );
        }

        final FormDataParserProvider provider = FormDataParserProvider.findByContentType(request.getContentType());
        final FormDataParser parser = this.getParser(provider);

        if (!transferEncodingValues.isEmpty()) {
            this.validateChunkedTransferEncoding(transferEncodingValues);
            final ChunkedInputStream chunkedStream = new ChunkedInputStream(inputStream, this.maxRequestSize);
            request.setContentLengthLong(-1L);
            parser.parseBodyParams(chunkedStream, request);
            chunkedStream.drainToEnd();
            request.setContentLengthLong(chunkedStream.getTotalBytesRead());
            return;
        }

        if (!contentLengthValues.isEmpty()) {
            final long contentLength = this.parseAndValidateContentLength(contentLengthValues);
            request.setContentLengthLong(contentLength);
            if (contentLength > this.maxRequestSize) {
                throw new RequestTooBigException(REQUEST_TOO_BIG_MSG, contentLength);
            }
            if (contentLength > 0) {
                parser.parseBodyParams(inputStream, request);
            }
            return;
        }

        // RFC 9112 §6.3: without Content-Length or Transfer-Encoding, request message body length is 0.
        request.setContentLengthLong(0L);
    }

    private void validateChunkedTransferEncoding(List<String> transferEncodingValues) {
        final List<String> codings = new ArrayList<>();
        for (String headerVal : transferEncodingValues) {
            for (String token : headerVal.split(",")) {
                final String normalized = token.trim().toLowerCase(Locale.ROOT);
                if (!normalized.isEmpty()) {
                    codings.add(normalized);
                }
            }
        }
        if (codings.isEmpty()) {
            throw new CannotParseRequestException("Empty Transfer-Encoding header.", HttpStatus.BAD_REQUEST);
        }
        if (codings.size() != 1 || !"chunked".equals(codings.get(0))) {
            throw new CannotParseRequestException(
                    "Unsupported Transfer-Encoding: " + String.join(", ", codings),
                    HttpStatus.NOT_IMPLEMENTED
            );
        }
    }

    private long parseAndValidateContentLength(List<String> contentLengthValues) {
        Long agreedLength = null;
        for (String headerVal : contentLengthValues) {
            for (String token : headerVal.split(",")) {
                final String trimmed = token.trim();
                if (trimmed.isEmpty() || !isAllAsciiDigits(trimmed)) {
                    throw new CannotParseRequestException("Invalid Content-Length header: " + trimmed, HttpStatus.BAD_REQUEST);
                }
                final long parsed;
                try {
                    parsed = Long.parseLong(trimmed);
                } catch (NumberFormatException ex) {
                    throw new RequestTooBigException(REQUEST_TOO_BIG_MSG, Long.MAX_VALUE);
                }
                if (agreedLength == null) {
                    agreedLength = parsed;
                } else if (agreedLength != parsed) {
                    throw new CannotParseRequestException("Conflicting Content-Length headers.", HttpStatus.BAD_REQUEST);
                }
            }
        }
        if (agreedLength == null) {
            throw new CannotParseRequestException("Empty Content-Length header.", HttpStatus.BAD_REQUEST);
        }
        return agreedLength;
    }

    private FormDataParser getParser(FormDataParserProvider provider) {
        final FormDataParser parser = this.parserByProvider.get(provider);
        if (parser == null) {
            throw new CannotParseRequestException(
                    String.format("Could not find %s form data parser", provider),
                    HttpStatus.INTERNAL_SERVER_ERROR
            );
        }
        return parser;
    }

    /**
     * RFC 3986 §5.2.4 dot-segment normalization on decoded HTTP request paths.
     * Collapses repeated slashes, backslashes, and {@code .} / {@code ..} segments, and rejects
     * {@code ..} traversal above root with HTTP 400 Bad Request so all downstream handlers
     * (Toyote, WebSocket, Broccolina, Summer Security) see the exact same canonical path.
     */
    static String normalizeRequestPath(String decodedPath) {
        if (decodedPath == null || decodedPath.isEmpty()) {
            return "/";
        }
        if ("*".equals(decodedPath)) {
            return "*";
        }
        final String slashNormalized = decodedPath.replace('\\', '/');
        final boolean preserveTrailingSlash = slashNormalized.endsWith("/")
                || slashNormalized.endsWith("/.")
                || slashNormalized.endsWith("/..");

        final Deque<String> segments = new ArrayDeque<>();
        int start = 0;
        final int len = slashNormalized.length();
        while (start < len) {
            int end = slashNormalized.indexOf('/', start);
            if (end < 0) {
                end = len;
            }
            if (end > start) {
                final String seg = slashNormalized.substring(start, end);
                if ("..".equals(seg)) {
                    if (segments.isEmpty()) {
                        throw new CannotParseRequestException(
                                "Path traversal above root is not allowed.",
                                HttpStatus.BAD_REQUEST
                        );
                    }
                    segments.removeLast();
                } else if (!".".equals(seg)) {
                    segments.addLast(seg);
                }
            }
            start = end + 1;
        }

        if (segments.isEmpty()) {
            return "/";
        }
        final String joined = "/" + String.join("/", segments);
        return preserveTrailingSlash ? joined + "/" : joined;
    }

    /**
     * RFC 3986 percent-decoding for URI paths: decodes {@code %HH} UTF-8 octets ONLY,
     * preserving literal {@code +} characters.
     */
    static String percentDecodePath(String rawPath) {
        if (rawPath.indexOf('%') < 0) {
            return rawPath;
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream(rawPath.length());
        for (int i = 0; i < rawPath.length(); i++) {
            final char c = rawPath.charAt(i);
            if (c == '%') {
                if (i + 2 >= rawPath.length()) {
                    throw new CannotParseRequestException("Truncated percent-encoding in request URI.", HttpStatus.BAD_REQUEST);
                }
                final int hi = Character.digit(rawPath.charAt(i + 1), 16);
                final int lo = Character.digit(rawPath.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) {
                    throw new CannotParseRequestException("Invalid percent-encoding in request URI.", HttpStatus.BAD_REQUEST);
                }
                out.write((hi << 4) | lo);
                i += 2;
            } else {
                out.write(c);
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static String formDecode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw new CannotParseRequestException("Malformed URL-encoded query parameter.", HttpStatus.BAD_REQUEST, ex);
        }
    }

    private static String trimOws(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && (s.charAt(start) == ' ' || s.charAt(start) == '\t')) {
            start++;
        }
        while (end > start && (s.charAt(end - 1) == ' ' || s.charAt(end - 1) == '\t')) {
            end--;
        }
        return s.substring(start, end);
    }

    private static boolean isAllAsciiDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidToken(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            if (!isTchar(c)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isTchar(char c) {
        return (c >= '0' && c <= '9')
                || (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || c == '!' || c == '#' || c == '$' || c == '%' || c == '&'
                || c == '\'' || c == '*' || c == '+' || c == '-' || c == '.'
                || c == '^' || c == '_' || c == '`' || c == '|' || c == '~';
    }

    private static boolean getBoolConfig(JavacheConfigService cfg, JavacheConfigValue key, boolean def) {
        if (cfg == null) {
            return def;
        }
        final Object v = cfg.getConfigParam(key);
        return v instanceof Boolean b ? b : def;
    }

    private static int getIntConfig(JavacheConfigService cfg, JavacheConfigValue key, int def) {
        if (cfg == null) {
            return def;
        }
        final Object v = cfg.getConfigParam(key);
        return v instanceof Number n ? n.intValue() : def;
    }

    private static long getLongConfig(JavacheConfigService cfg, JavacheConfigValue key, long def) {
        if (cfg == null) {
            return def;
        }
        final Object v = cfg.getConfigParam(key);
        return v instanceof Number n ? n.longValue() : def;
    }
}
