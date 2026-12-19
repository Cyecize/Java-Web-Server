package com.cyecize.toyote.services;

import com.cyecize.http.HttpRequest;
import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.toyote.MultipartConstants;
import com.cyecize.toyote.exceptions.CannotParseRequestException;
import com.cyecize.toyote.models.MultipartEntry;
import com.cyecize.toyote.models.MultipartFileImpl;
import com.cyecize.toyote.utils.MultipartParserListener;
import org.synchronoss.cloud.nio.multipart.Multipart;
import org.synchronoss.cloud.nio.multipart.MultipartContext;
import org.synchronoss.cloud.nio.multipart.NioMultipartParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@Service
public class FormDataParserMultipartImpl implements FormDataParser {

    private final LoggingService loggingService;

    private final boolean showRequestLog;

    @Autowired
    public FormDataParserMultipartImpl(LoggingService loggingService,
                                       JavacheConfigService configService) {
        this.loggingService = loggingService;
        this.showRequestLog = configService.getConfigParam(JavacheConfigValue.SHOW_REQUEST_LOG, boolean.class);
    }

    @Override
    public void parseBodyParams(InputStream inputStream, HttpRequest request) throws CannotParseRequestException {
        try {
            this.parseMultipartBody(inputStream, request);
        } catch (IOException e) {
            throw new CannotParseRequestException(e.getMessage(), e);
        }
    }

    private void parseMultipartBody(InputStream inputStream, HttpRequest request) throws IOException {
        final int contentLength = request.getContentLength();
        if (contentLength <= 0) {
            return;
        }

        final MultipartContext context = new MultipartContext(
                request.getContentType(),
                contentLength,
                StandardCharsets.UTF_8.name()
        );

        try (NioMultipartParser parser = Multipart.multipart(context).forNIO(
                new MultipartParserListener(this::errorCallback, multipartEntry -> this.successCallback(multipartEntry, request))
        )) {
            final byte[] buffer = new byte[8192];
            int leftToRead = contentLength;

            while (leftToRead > 0) {
                final int toRead = Math.min(buffer.length, leftToRead);
                final int bytesRead = inputStream.read(buffer, 0, toRead);
                if (bytesRead == -1) {
                    throw new CannotParseRequestException("Unexpected EOF while reading multipart body.");
                }
                parser.write(buffer, 0, bytesRead);
                leftToRead -= bytesRead;
            }
        }
    }

    private void errorCallback(Throwable cause) {
        throw new CannotParseRequestException(cause != null ? cause.getMessage() : "Multipart parse error", cause);
    }

    private void successCallback(MultipartEntry multipartEntry, HttpRequest request) {
        try {
            final Map<String, String> contentDispositionData = multipartEntry.getContentDispositionData();
            final String fileName = contentDispositionData.get(MultipartConstants.NIO_FILE_PARAM_NAME);
            final String fieldName = contentDispositionData.get(MultipartConstants.NIO_FIELD_PARAM_NAME);

            // Detect files by presence of filename parameter (fallback to non-null contentType)
            if (fileName == null && multipartEntry.getContentType() == null) {
                try (InputStream is = multipartEntry.getInputStream()) {
                    final String fieldVal = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                    if (fieldName != null) {
                        request.addBodyParameter(fieldName, fieldVal);
                    }
                }
            } else {
                // Read part content cleanly before parser closes its underlying stream storage
                final byte[] fileBytes;
                try (InputStream is = multipartEntry.getInputStream()) {
                    fileBytes = is.readAllBytes();
                }
                request.addMultipartFile(new MultipartFileImpl(
                        fileBytes.length,
                        multipartEntry.getContentType(),
                        fileName,
                        fieldName,
                        new ByteArrayInputStream(fileBytes)
                ));
            }
        } catch (IOException ex) {
            throw new CannotParseRequestException(ex.getMessage(), ex);
        }
    }
}
