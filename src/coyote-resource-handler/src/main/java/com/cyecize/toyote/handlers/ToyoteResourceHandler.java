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
import com.cyecize.toyote.exceptions.ResourceNotFoundException;
import com.cyecize.toyote.services.ResourceLocationService;
import com.cyecize.toyote.services.ResponsePopulationService;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.zip.GZIPOutputStream;

/**
 * Request handler responsible for serving static resources with:
 * - {@link ResourceAccessGuardRegistry} security enforcement regardless of handler order
 * - Conditional caching ({@code ETag}, {@code Last-Modified}, {@code 304 Not Modified})
 * - HTTP byte-range streaming ({@code Accept-Ranges: bytes}, {@code 206 Partial Content}, {@code 416})
 * - Optional gzip compression for compressible text/JS/CSS/JSON/SVG files
 * - {@code HEAD} support without body transfer
 */
@Service
public class ToyoteResourceHandler implements RequestHandler {

    private static final long GZIP_MIN_BYTES = 1024L;
    private static final long GZIP_MAX_BYTES = 10L * 1024L * 1024L;

    private final ResourceLocationService resourceLocationService;

    private final ResponsePopulationService responsePopulationService;

    private final JavacheConfigService configService;

    private boolean gzipEnabled = true;

    @Autowired
    public ToyoteResourceHandler(
            ResourceLocationService resourceLocationService,
            ResponsePopulationService responsePopulationService,
            JavacheConfigService configService) {
        this.resourceLocationService = resourceLocationService;
        this.responsePopulationService = responsePopulationService;
        this.configService = configService;
    }

    @Override
    public void init() {
        this.responsePopulationService.init();
        final Object gzipCfg = this.configService.getConfigParam(JavacheConfigValue.ENABLE_GZIP_COMPRESSION);
        this.gzipEnabled = gzipCfg == null || Boolean.TRUE.equals(gzipCfg);
    }

    @Override
    public boolean handleRequest(InputStream inputStream, OutputStream outputStream, RequestHandlerSharedData sharedData)
            throws IOException {
        final HttpRequest request = sharedData.getObject(SharedDataPropertyNames.HTTP_REQUEST, HttpRequest.class);
        final HttpResponse response = sharedData.getObject(SharedDataPropertyNames.HTTP_RESPONSE, HttpResponse.class);

        final String method = request.getMethod();
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            return false;
        }

        final File resource;
        try {
            resource = this.resourceLocationService.locateResource(request.getRequestURL());
        } catch (ResourceNotFoundException ignored) {
            return false;
        }

        // Enforce application-level security guards (e.g. Summer Security) regardless of handler order!
        if (!ResourceAccessGuardRegistry.checkAccess(request, response, outputStream, sharedData)) {
            return true;
        }

        this.serveFile(request, response, resource, outputStream);
        return true;
    }

    public void serveFile(HttpRequest request, HttpResponse response, File resource, OutputStream outputStream)
            throws IOException {
        final long fileLength = resource.length();
        final long lastModifiedMillis = (resource.lastModified() / 1000L) * 1000L;
        final String etag = "\"" + fileLength + "-" + lastModifiedMillis + "\"";
        final String lastModifiedHeader = DateTimeFormatter.RFC_1123_DATE_TIME.format(
                Instant.ofEpochMilli(lastModifiedMillis).atOffset(ZoneOffset.UTC)
        );

        this.responsePopulationService.handleResourceFoundResponse(request, response, resource, fileLength);
        response.addHeader("ETag", etag);
        response.addHeader("Last-Modified", lastModifiedHeader);
        response.addHeader("Accept-Ranges", "bytes");

        // Conditional request check (304 Not Modified)
        if (isNotModified(request, etag, lastModifiedMillis)) {
            response.setStatusCode(HttpStatus.NOT_MODIFIED);
            response.getHeaders().remove("Content-Length");
            response.getHeaders().remove("Content-Type");
            response.setContent(new byte[0]);
            Http1ResponseWriter.INSTANCE.writeResponse(request, response, outputStream);
            return;
        }

        // Byte-Range support (206 Partial Content / 416 Range Not Satisfiable)
        final String rangeHeader = request.getHeader("Range");
        if (rangeHeader != null && rangeHeader.toLowerCase(Locale.ROOT).startsWith("bytes=")) {
            this.serveByteRange(request, response, resource, fileLength, rangeHeader, outputStream);
            return;
        }

        final boolean isHead = Http1ResponseWriter.isHeadRequest(request);
        final String contentType = response.getHeader("Content-Type");

        if (!isHead
                && this.gzipEnabled
                && fileLength >= GZIP_MIN_BYTES
                && fileLength <= GZIP_MAX_BYTES
                && acceptsGzip(request)
                && isCompressibleMediaType(contentType)) {
            final byte[] compressed = gzipFile(resource);
            response.addHeader("Content-Encoding", "gzip");
            response.addHeader("Vary", "Accept-Encoding");
            response.addHeader("Content-Length", String.valueOf(compressed.length));
            response.setContent(compressed);
            Http1ResponseWriter.INSTANCE.writeResponse(request, response, outputStream);
            return;
        }

        Http1ResponseWriter.INSTANCE.writeHeaders(request, response, outputStream);
        if (!isHead) {
            try (FileInputStream fis = new FileInputStream(resource)) {
                transferStream(fis, outputStream);
            }
        }
        outputStream.flush();
    }

    private void serveByteRange(HttpRequest request, HttpResponse response, File resource,
                                long fileLength, String rangeHeader, OutputStream outputStream) throws IOException {
        final long[] range = parseSingleByteRange(rangeHeader, fileLength);
        if (range == null) {
            response.setStatusCode(HttpStatus.RANGE_NOT_SATISFIABLE);
            response.addHeader("Content-Range", "bytes */" + fileLength);
            response.addHeader("Content-Length", "0");
            response.setContent(new byte[0]);
            Http1ResponseWriter.INSTANCE.writeResponse(request, response, outputStream);
            return;
        }

        final long start = range[0];
        final long end = range[1];
        final long rangeLength = end - start + 1;

        response.setStatusCode(HttpStatus.PARTIAL_CONTENT);
        response.addHeader("Content-Range", "bytes " + start + "-" + end + "/" + fileLength);
        response.addHeader("Content-Length", String.valueOf(rangeLength));
        Http1ResponseWriter.INSTANCE.writeHeaders(request, response, outputStream);

        if (!Http1ResponseWriter.isHeadRequest(request)) {
            try (RandomAccessFile raf = new RandomAccessFile(resource, "r")) {
                raf.seek(start);
                final byte[] buffer = new byte[8192];
                long remaining = rangeLength;
                while (remaining > 0) {
                    final int toRead = (int) Math.min(buffer.length, remaining);
                    final int read = raf.read(buffer, 0, toRead);
                    if (read == -1) {
                        break;
                    }
                    outputStream.write(buffer, 0, read);
                    remaining -= read;
                }
            }
        }
        outputStream.flush();
    }

    public static long[] parseSingleByteRange(String rangeHeader, long totalLength) {
        if (totalLength <= 0) {
            return null;
        }
        final String spec = rangeHeader.substring("bytes=".length()).trim();
        if (spec.contains(",")) {
            // Multi-range not needed; serve first range cleanly or reject
            return null;
        }
        final int dash = spec.indexOf('-');
        if (dash < 0) {
            return null;
        }
        final String startStr = spec.substring(0, dash).trim();
        final String endStr = spec.substring(dash + 1).trim();

        try {
            final long start;
            final long end;
            if (startStr.isEmpty()) {
                // Suffix range: bytes=-500 (last 500 bytes)
                final long suffix = Long.parseLong(endStr);
                if (suffix <= 0) {
                    return null;
                }
                start = Math.max(0L, totalLength - suffix);
                end = totalLength - 1;
            } else {
                start = Long.parseLong(startStr);
                if (start < 0 || start >= totalLength) {
                    return null;
                }
                if (endStr.isEmpty()) {
                    end = totalLength - 1;
                } else {
                    end = Math.min(Long.parseLong(endStr), totalLength - 1);
                    if (end < start) {
                        return null;
                    }
                }
            }
            return new long[]{start, end};
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static boolean isNotModified(HttpRequest request, String etag, long lastModifiedMillis) {
        final String ifNoneMatch = request.getHeader("If-None-Match");
        if (ifNoneMatch != null && !ifNoneMatch.isBlank()) {
            for (String candidate : ifNoneMatch.split(",")) {
                final String trimmed = candidate.trim();
                if ("*".equals(trimmed) || etag.equals(trimmed) || ("W/" + etag).equals(trimmed)) {
                    return true;
                }
            }
            return false;
        }

        final String ifModifiedSince = request.getHeader("If-Modified-Since");
        if (ifModifiedSince != null && !ifModifiedSince.isBlank()) {
            try {
                final long clientMillis = ZonedDateTime.parse(ifModifiedSince.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli();
                return lastModifiedMillis <= clientMillis;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private static boolean acceptsGzip(HttpRequest request) {
        final String acceptEncoding = request.getHeader("Accept-Encoding");
        return acceptEncoding != null && acceptEncoding.toLowerCase(Locale.ROOT).contains("gzip");
    }

    private static boolean isCompressibleMediaType(String contentType) {
        if (contentType == null) {
            return false;
        }
        final int semi = contentType.indexOf(';');
        final String mime = (semi >= 0 ? contentType.substring(0, semi) : contentType).trim().toLowerCase(Locale.ROOT);
        return mime.startsWith("text/")
                || mime.equals("application/javascript")
                || mime.equals("application/json")
                || mime.equals("application/xml")
                || mime.equals("image/svg+xml")
                || mime.endsWith("+json")
                || mime.endsWith("+xml");
    }

    private static byte[] gzipFile(File file) throws IOException {
        final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(baos);
             FileInputStream fis = new FileInputStream(file)) {
            transferStream(fis, gzip);
        }
        return baos.toByteArray();
    }

    @Override
    public int order() {
        return this.configService.getConfigParam(JavacheConfigValue.TOYOTE_RESOURCE_HANDLER_ORDER, int.class);
    }

    private static void transferStream(InputStream inputStream, OutputStream outputStream) throws IOException {
        final byte[] buffer = new byte[8192];
        int read;
        while ((read = inputStream.read(buffer)) != -1) {
            outputStream.write(buffer, 0, read);
        }
    }
}
