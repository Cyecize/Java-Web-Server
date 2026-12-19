package com.cyecize.toyote.handlers;

import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpResponse;
import com.cyecize.http.HttpResponseImpl;
import com.cyecize.http.HttpStatus;
import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.api.RequestHandler;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.SharedDataPropertyNames;
import com.cyecize.toyote.exceptions.RequestTooBigException;
import com.cyecize.toyote.services.ErrorHandlingService;
import com.cyecize.toyote.services.HttpRequestParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Request handler responsible for reading and parsing the request input stream.
 * This request is always first to be executed.
 */
@Service
public class ToyoteRequestHandler implements RequestHandler {

    private final HttpRequestParser httpRequestParser;

    private final ErrorHandlingService errorHandlingService;

    @Autowired
    public ToyoteRequestHandler(HttpRequestParser httpRequestParser, ErrorHandlingService errorHandlingService) {
        this.httpRequestParser = httpRequestParser;
        this.errorHandlingService = errorHandlingService;
    }

    @Override
    public void init() {

    }

    @Override
    public boolean handleRequest(InputStream inputStream, OutputStream outputStream, RequestHandlerSharedData sharedData)
            throws IOException {
        try {
            final HttpRequest request = this.httpRequestParser.parseHttpRequest(inputStream, sharedData);
            final HttpResponse response = new HttpResponseImpl();

            sharedData.addObject(SharedDataPropertyNames.HTTP_REQUEST, request);
            sharedData.addObject(SharedDataPropertyNames.HTTP_RESPONSE, response);
        } catch (RequestTooBigException ex) {
            this.disposeInputStream(ex.getContentLength(), inputStream);
            return this.errorHandlingService.handleRequestTooBig(outputStream, ex, new HttpResponseImpl());
        } catch (Exception e) {
            return this.errorHandlingService.handleException(outputStream, e, new HttpResponseImpl(), HttpStatus.BAD_REQUEST);
        }

        return false;
    }

    @Override
    public int order() {
        return Integer.MIN_VALUE;
    }

    /**
     * Drains up to {@code length} remaining bytes (capped for DoS safety) using blocking reads
     * and exits cleanly on EOF without busy-spinning on {@code inputStream.available()}.
     */
    private void disposeInputStream(int length, InputStream inputStream) throws IOException {
        final int maxDrainBytes = Math.min(Math.max(length, 0), 1024 * 1024);
        final byte[] buffer = new byte[4096];
        int leftToRead = maxDrainBytes;

        while (leftToRead > 0) {
            final int toRead = Math.min(buffer.length, leftToRead);
            final int read = inputStream.read(buffer, 0, toRead);
            if (read == -1) {
                break;
            }
            leftToRead -= read;
        }
    }
}
