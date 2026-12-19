package com.cyecize.toyote.services;

import com.cyecize.http.Http1ResponseWriter;
import com.cyecize.http.HttpResponse;
import com.cyecize.http.HttpStatus;
import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.toyote.exceptions.RequestTooBigException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/**
 * Service for writing safe HTTP error responses (respecting {@code JAVACHE_PRINT_EXCEPTIONS}).
 */
@Service
public class ErrorHandlingServiceImpl implements ErrorHandlingService {

    private final JavacheConfigService configService;

    @Autowired
    public ErrorHandlingServiceImpl(JavacheConfigService configService) {
        this.configService = configService;
    }

    @Override
    public boolean handleRequestTooBig(OutputStream outputStream, RequestTooBigException ex, HttpResponse response)
            throws IOException {
        return this.handleException(outputStream, ex, response, HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @Override
    public boolean handleException(OutputStream outputStream, Throwable throwable, HttpResponse response)
            throws IOException {
        return this.handleException(outputStream, throwable, response, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Override
    public boolean handleException(OutputStream outputStream, Throwable throwable,
                                   HttpResponse response, HttpStatus status) throws IOException {
        final HttpStatus effectiveStatus = status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
        response.setStatusCode(effectiveStatus);
        response.addHeader("Content-Type", "text/plain; charset=UTF-8");

        final boolean printStackTrace = Boolean.TRUE.equals(
                this.configService.getConfigParam(JavacheConfigValue.JAVACHE_PRINT_EXCEPTIONS, boolean.class)
        );

        final byte[] body;
        if (printStackTrace && throwable != null) {
            final ByteArrayOutputStream byteOutputStream = new ByteArrayOutputStream();
            try (PrintWriter pw = new PrintWriter(byteOutputStream, true, StandardCharsets.UTF_8)) {
                throwable.printStackTrace(pw);
            }
            body = byteOutputStream.toByteArray();
        } else {
            body = (effectiveStatus.getStatusCode() + " " + effectiveStatus.getStatusPhrase())
                    .getBytes(StandardCharsets.UTF_8);
        }

        response.addHeader("Content-Length", String.valueOf(body.length));
        response.setContent(body);
        Http1ResponseWriter.INSTANCE.writeResponse(null, response, outputStream);
        return true;
    }
}
