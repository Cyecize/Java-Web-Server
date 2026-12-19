package com.cyecize.toyote.handlers;

import com.cyecize.http.HttpRequest;
import com.cyecize.http.MultipartFile;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.api.RequestDestroyHandler;
import com.cyecize.javache.api.RequestHandlerSharedData;
import com.cyecize.javache.api.SharedDataPropertyNames;

import java.io.IOException;
import java.io.InputStream;

/**
 * Closes all multipart file streams independently so one failure never skips closing remaining files.
 */
@Service
public class ToyoteRequestDestroyHandler implements RequestDestroyHandler {

    @Override
    public void destroy(RequestHandlerSharedData sharedData) {
        final HttpRequest request = sharedData.getObject(SharedDataPropertyNames.HTTP_REQUEST, HttpRequest.class);
        if (request == null || request.getMultipartFiles() == null) {
            return;
        }

        for (MultipartFile multipartFile : request.getMultipartFiles()) {
            try {
                final InputStream is = multipartFile.getInputStream();
                if (is != null) {
                    is.close();
                }
            } catch (IOException ignored) {
                // Continue closing remaining streams
            }
        }
    }
}
