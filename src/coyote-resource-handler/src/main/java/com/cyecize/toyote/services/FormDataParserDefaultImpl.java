package com.cyecize.toyote.services;

import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpStatus;
import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.toyote.ToyoteConstants;
import com.cyecize.toyote.exceptions.CannotParseRequestException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Service
public class FormDataParserDefaultImpl implements FormDataParser {

    private static final String FORM_URLENCODED = "application/x-www-form-urlencoded";

    private final LoggingService loggingService;

    private final boolean showRequestLog;

    @Autowired
    public FormDataParserDefaultImpl(LoggingService loggingService,
                                     JavacheConfigService configService) {
        this.loggingService = loggingService;
        final Object logParam = configService != null ? configService.getConfigParam(JavacheConfigValue.SHOW_REQUEST_LOG) : null;
        this.showRequestLog = Boolean.TRUE.equals(logParam);
    }

    @Override
    public void parseBodyParams(InputStream inputStream, HttpRequest request) throws CannotParseRequestException {
        try {
            final byte[] rawBytes = this.readBodyBytes(inputStream, request);
            request.setRawBodyBytes(rawBytes);

            if (rawBytes.length == 0) {
                return;
            }

            final Charset charset = resolveCharset(request.getContentType());
            final String body = new String(rawBytes, charset);
            if (this.showRequestLog && this.loggingService != null) {
                this.loggingService.info(body);
            }

            request.addBodyParameter(ToyoteConstants.RAW_BODY_PARAM_NAME, body);

            if (shouldParseFormUrlEncoded(request.getContentType())) {
                this.parseFormUrlEncoded(body, charset, request);
            }
        } catch (CannotParseRequestException ex) {
            throw ex;
        } catch (IOException e) {
            throw new CannotParseRequestException(e.getMessage(), HttpStatus.BAD_REQUEST, e);
        }
    }

    private byte[] readBodyBytes(InputStream inputStream, HttpRequest request) throws IOException {
        final long contentLength = request.getContentLengthLong();
        if (contentLength == 0L) {
            return new byte[0];
        }

        if (contentLength < 0L) {
            // ChunkedInputStream reads until 0-size chunk and enforces maxRequestSize
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }

        if (contentLength > Integer.MAX_VALUE - 8) {
            throw new CannotParseRequestException("Request body too large to buffer in memory.", HttpStatus.PAYLOAD_TOO_LARGE);
        }

        final int expected = (int) contentLength;
        // Read incrementally so an attacker declaring a large Content-Length without sending body
        // bytes cannot force immediate heap pre-allocation of up to MAX_REQUEST_SIZE per connection.
        final int initialCap = Math.min(expected, 8192);
        final ByteArrayOutputStream out = new ByteArrayOutputStream(initialCap);
        final byte[] buffer = new byte[initialCap];
        int remaining = expected;
        while (remaining > 0) {
            final int toRead = Math.min(remaining, buffer.length);
            final int read = inputStream.read(buffer, 0, toRead);
            if (read == -1) {
                throw new CannotParseRequestException(
                        "Unexpected EOF while reading request body (expected " + expected + " bytes, got " + (expected - remaining) + ").",
                        HttpStatus.BAD_REQUEST
                );
            }
            out.write(buffer, 0, read);
            remaining -= read;
        }
        return out.toByteArray();
    }

    private void parseFormUrlEncoded(String requestBody, Charset charset, HttpRequest request) {
        if (requestBody.trim().isEmpty()) {
            return;
        }
        final String[] bodyParamPairs = requestBody.split("&");
        for (String bodyParamPair : bodyParamPairs) {
            if (bodyParamPair.isEmpty()) {
                continue;
            }
            final int eq = bodyParamPair.indexOf('=');
            final String paramKey;
            final String value;
            if (eq >= 0) {
                paramKey = this.decode(bodyParamPair.substring(0, eq), charset);
                value = this.decode(bodyParamPair.substring(eq + 1), charset);
            } else {
                paramKey = this.decode(bodyParamPair, charset);
                value = null;
            }
            request.addBodyParameter(paramKey, value);
        }
    }

    private static boolean shouldParseFormUrlEncoded(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            // Backwards compatibility for clients posting form data without an explicit Content-Type header
            return true;
        }
        final int semi = contentType.indexOf(';');
        final String mediaType = (semi >= 0 ? contentType.substring(0, semi) : contentType)
                .trim()
                .toLowerCase(Locale.ROOT);
        return FORM_URLENCODED.equals(mediaType);
    }

    private static Charset resolveCharset(String contentType) {
        if (contentType == null) {
            return StandardCharsets.UTF_8;
        }
        final String[] parts = contentType.split(";");
        for (int i = 1; i < parts.length; i++) {
            final String param = parts[i].trim();
            final int eq = param.indexOf('=');
            if (eq > 0 && "charset".equalsIgnoreCase(param.substring(0, eq).trim())) {
                String cs = param.substring(eq + 1).trim();
                if (cs.length() >= 2 && cs.startsWith("\"") && cs.endsWith("\"")) {
                    cs = cs.substring(1, cs.length() - 1);
                }
                try {
                    return Charset.forName(cs);
                } catch (Exception ignored) {
                    return StandardCharsets.UTF_8;
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    private String decode(String str, Charset charset) {
        try {
            return URLDecoder.decode(str, charset);
        } catch (Exception ex) {
            if (this.loggingService != null) {
                this.loggingService.warning("Error while URL decoding string: " + str);
            }
            return str;
        }
    }
}
