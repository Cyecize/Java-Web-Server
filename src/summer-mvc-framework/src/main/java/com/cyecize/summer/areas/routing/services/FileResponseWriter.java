package com.cyecize.summer.areas.routing.services;

import com.cyecize.http.HttpStatus;
import com.cyecize.solet.HttpSoletRequest;
import com.cyecize.solet.HttpSoletResponse;
import com.cyecize.solet.SoletOutputStream;
import com.cyecize.summer.areas.routing.exceptions.ActionInvocationException;
import com.cyecize.summer.areas.routing.exceptions.HttpNotFoundException;
import com.cyecize.summer.common.models.FileResponse;
import com.cyecize.summer.constants.ContentTypes;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * Streams {@link FileResponse} payloads directly to {@link SoletOutputStream} with RFC 5987 UTF-8
 * {@code Content-Disposition}, MIME detection, {@code ETag}/{@code 304}, and HTTP {@code Range}/{@code 206}.
 */
public final class FileResponseWriter {

    private static final Map<String, String> FALLBACK_MIME_TYPES = Map.ofEntries(
            Map.entry("html", "text/html"),
            Map.entry("htm", "text/html"),
            Map.entry("css", "text/css"),
            Map.entry("js", "application/javascript"),
            Map.entry("mjs", "application/javascript"),
            Map.entry("json", "application/json"),
            Map.entry("xml", "application/xml"),
            Map.entry("txt", "text/plain"),
            Map.entry("csv", "text/csv"),
            Map.entry("pdf", "application/pdf"),
            Map.entry("zip", "application/zip"),
            Map.entry("gz", "application/gzip"),
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"),
            Map.entry("svg", "image/svg+xml"),
            Map.entry("ico", "image/x-icon"),
            Map.entry("mp4", "video/mp4"),
            Map.entry("webm", "video/webm"),
            Map.entry("mp3", "audio/mpeg"),
            Map.entry("wav", "audio/wav"),
            Map.entry("woff", "font/woff"),
            Map.entry("woff2", "font/woff2")
    );

    private FileResponseWriter() {
    }

    public static void write(FileResponse fileResponse, HttpSoletRequest request, HttpSoletResponse response)
            throws HttpNotFoundException {
        for (Map.Entry<String, String> entry : fileResponse.getHeaders().entrySet()) {
            response.addHeader(entry.getKey(), entry.getValue());
        }

        if (fileResponse.getFilePath() != null) {
            writePath(fileResponse, request, response);
        } else if (fileResponse.getInputStream() != null) {
            writeStream(fileResponse, request, response);
        } else {
            throw new ActionInvocationException("FileResponse has neither a Path nor an InputStream.", null);
        }
    }

    private static void writePath(FileResponse fileResponse, HttpSoletRequest request, HttpSoletResponse response)
            throws HttpNotFoundException {
        final Path path = fileResponse.getFilePath();
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            throw new HttpNotFoundException(path.getFileName() != null ? path.getFileName().toString() : "file");
        }

        try {
            final long fileLength = Files.size(path);
            final long lastModifiedMillis = (Files.getLastModifiedTime(path).toMillis() / 1000L) * 1000L;
            final String etag = "\"" + fileLength + "-" + lastModifiedMillis + "\"";
            final String lastModifiedHeader = DateTimeFormatter.RFC_1123_DATE_TIME.format(
                    Instant.ofEpochMilli(lastModifiedMillis).atOffset(ZoneOffset.UTC)
            );
            final String contentType = resolveContentType(fileResponse, path);

            response.addHeader("Content-Type", contentType);
            response.addHeader("Content-Disposition", buildContentDisposition(fileResponse.isAttachment(), fileResponse.getFileName()));
            response.addHeader("ETag", etag);
            response.addHeader("Last-Modified", lastModifiedHeader);
            if (fileResponse.isRangeEnabled()) {
                response.addHeader("Accept-Ranges", "bytes");
            }

            if (isNotModified(request, etag, lastModifiedMillis)) {
                response.setStatusCode(HttpStatus.NOT_MODIFIED);
                response.getHeaders().remove("Content-Length");
                response.getHeaders().remove("Content-Type");
                response.setContent(new byte[0]);
                return;
            }

            final String rangeHeader = fileResponse.isRangeEnabled() && request != null ? request.getHeader("Range") : null;
            if (rangeHeader != null && rangeHeader.toLowerCase(Locale.ROOT).startsWith("bytes=")) {
                writePathRange(path, fileLength, rangeHeader, request, response);
                return;
            }

            if (response.getStatusCode() == null) {
                response.setStatusCode(HttpStatus.OK);
            }
            response.addHeader("Content-Length", String.valueOf(fileLength));

            final SoletOutputStream out = response.getOutputStream();
            if (request != null && "HEAD".equalsIgnoreCase(request.getMethod())) {
                out.write();
                return;
            }

            try (InputStream is = Files.newInputStream(path)) {
                transfer(is, out);
            }
            out.finish();
        } catch (IOException ex) {
            throw new ActionInvocationException("Failed to stream FileResponse: " + ex.getMessage(), ex);
        }
    }

    private static void writePathRange(Path path, long fileLength, String rangeHeader,
                                       HttpSoletRequest request, HttpSoletResponse response) throws IOException {
        final long[] range = parseSingleByteRange(rangeHeader, fileLength);
        if (range == null) {
            response.setStatusCode(HttpStatus.RANGE_NOT_SATISFIABLE);
            response.addHeader("Content-Range", "bytes */" + fileLength);
            response.addHeader("Content-Length", "0");
            response.setContent(new byte[0]);
            return;
        }

        final long start = range[0];
        final long end = range[1];
        final long length = end - start + 1;

        response.setStatusCode(HttpStatus.PARTIAL_CONTENT);
        response.addHeader("Content-Range", "bytes " + start + "-" + end + "/" + fileLength);
        response.addHeader("Content-Length", String.valueOf(length));

        final SoletOutputStream out = response.getOutputStream();
        if (request != null && "HEAD".equalsIgnoreCase(request.getMethod())) {
            out.write();
            return;
        }

        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            raf.seek(start);
            final byte[] buf = new byte[8192];
            long remaining = length;
            while (remaining > 0) {
                final int toRead = (int) Math.min(buf.length, remaining);
                final int read = raf.read(buf, 0, toRead);
                if (read == -1) {
                    break;
                }
                out.write(buf, 0, read);
                remaining -= read;
            }
        }
        out.finish();
    }

    private static void writeStream(FileResponse fileResponse, HttpSoletRequest request, HttpSoletResponse response) {
        final String contentType = fileResponse.getContentType() != null && !fileResponse.getContentType().isBlank()
                ? fileResponse.getContentType()
                : detectMimeByName(fileResponse.getFileName());

        if (response.getStatusCode() == null) {
            response.setStatusCode(HttpStatus.OK);
        }
        response.addHeader("Content-Type", contentType);
        response.addHeader("Content-Disposition", buildContentDisposition(fileResponse.isAttachment(), fileResponse.getFileName()));
        if (fileResponse.getContentLength() >= 0L) {
            response.addHeader("Content-Length", String.valueOf(fileResponse.getContentLength()));
        }

        final SoletOutputStream out = response.getOutputStream();
        try (InputStream is = fileResponse.getInputStream()) {
            if (request != null && "HEAD".equalsIgnoreCase(request.getMethod())) {
                out.write();
                return;
            }
            transfer(is, out);
            out.finish();
        } catch (IOException ex) {
            throw new ActionInvocationException("Failed to stream FileResponse InputStream: " + ex.getMessage(), ex);
        }
    }

    /**
     * Builds an RFC 5987 / RFC 6266 compliant {@code Content-Disposition} header safe against
     * CRLF injection and supporting full UTF-8 filenames (e.g., Cyrillic, CJK, spaces).
     */
    public static String buildContentDisposition(boolean attachment, String fileName) {
        final String disposition = attachment ? "attachment" : "inline";
        if (fileName == null || fileName.isBlank()) {
            return disposition;
        }
        final String sanitized = fileName.replaceAll("[\\r\\n\\u0000]", "_");
        final String asciiFallback = sanitized.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "'").replace("\\", "_");
        final String utf8Encoded = URLEncoder.encode(sanitized, StandardCharsets.UTF_8).replace("+", "%20");
        return disposition + "; filename=\"" + asciiFallback + "\"; filename*=UTF-8''" + utf8Encoded;
    }

    private static String resolveContentType(FileResponse fileResponse, Path path) {
        if (fileResponse.getContentType() != null && !fileResponse.getContentType().isBlank()) {
            return fileResponse.getContentType();
        }
        try {
            final String probed = Files.probeContentType(path);
            if (probed != null && !probed.isBlank()) {
                return probed;
            }
        } catch (IOException ignored) {
        }
        return detectMimeByName(fileResponse.getFileName());
    }

    private static String detectMimeByName(String fileName) {
        if (fileName != null) {
            final int dot = fileName.lastIndexOf('.');
            if (dot >= 0 && dot < fileName.length() - 1) {
                final String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
                final String mapped = FALLBACK_MIME_TYPES.get(ext);
                if (mapped != null) {
                    return mapped;
                }
            }
        }
        return ContentTypes.APPLICATION_OCTET_STREAM;
    }

    private static long[] parseSingleByteRange(String rangeHeader, long totalLength) {
        if (totalLength <= 0) {
            return null;
        }
        final String spec = rangeHeader.substring("bytes=".length()).trim();
        if (spec.contains(",")) {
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

    private static boolean isNotModified(HttpSoletRequest request, String etag, long lastModifiedMillis) {
        if (request == null) {
            return false;
        }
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

    private static void transfer(InputStream is, SoletOutputStream out) throws IOException {
        final byte[] buf = new byte[8192];
        int read;
        while ((read = is.read(buf)) != -1) {
            out.write(buf, 0, read);
        }
    }
}
