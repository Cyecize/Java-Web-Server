package com.cyecize.summer.common.models;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * First-class file download / inline streaming response model for Summer MVC controllers.
 * <p>
 * Supports:
 * <ul>
 *     <li>Disk-backed {@link Path} responses with automatic MIME detection, RFC 5987 UTF-8
 *         {@code Content-Disposition}, {@code ETag}/{@code Last-Modified}/{@code 304},
 *         HTTP byte-range streaming ({@code Accept-Ranges: bytes}, {@code 206 Partial Content},
 *         {@code 416 Range Not Satisfiable}), {@code HEAD} support, and constant-memory streaming.</li>
 *     <li>Arbitrary {@link InputStream} responses with optional known {@code contentLength}
 *         (or automatic HTTP/1.1 {@code Transfer-Encoding: chunked} when length is unknown).</li>
 * </ul>
 */
public class FileResponse {

    private final Path filePath;

    private final InputStream inputStream;

    private final String fileName;

    private String contentType;

    private final long contentLength;

    private boolean attachment;

    private boolean rangeEnabled = true;

    private final Map<String, String> headers = new LinkedHashMap<>();

    private FileResponse(Path filePath, InputStream inputStream, String fileName,
                         String contentType, long contentLength, boolean attachment) {
        this.filePath = filePath;
        this.inputStream = inputStream;
        this.fileName = fileName;
        this.contentType = contentType;
        this.contentLength = contentLength;
        this.attachment = attachment;
    }

    public static FileResponse download(Path path) {
        Objects.requireNonNull(path, "File path must not be null.");
        final Path fileNamePath = path.getFileName();
        return download(path, fileNamePath != null ? fileNamePath.toString() : "download");
    }

    public static FileResponse download(Path path, String fileName) {
        Objects.requireNonNull(path, "File path must not be null.");
        return new FileResponse(path, null, fileName, null, -1L, true);
    }

    public static FileResponse inline(Path path) {
        Objects.requireNonNull(path, "File path must not be null.");
        final Path fileNamePath = path.getFileName();
        return inline(path, fileNamePath != null ? fileNamePath.toString() : "file");
    }

    public static FileResponse inline(Path path, String fileName) {
        Objects.requireNonNull(path, "File path must not be null.");
        return new FileResponse(path, null, fileName, null, -1L, false);
    }

    public static FileResponse stream(InputStream inputStream, String fileName, String contentType, long contentLength) {
        Objects.requireNonNull(inputStream, "InputStream must not be null.");
        return new FileResponse(null, inputStream, fileName, contentType, contentLength, true);
    }

    public static FileResponse stream(InputStream inputStream, String fileName, String contentType) {
        return stream(inputStream, fileName, contentType, -1L);
    }

    public FileResponse contentType(String contentType) {
        this.contentType = contentType;
        return this;
    }

    public FileResponse inline() {
        this.attachment = false;
        return this;
    }

    public FileResponse attachment() {
        this.attachment = true;
        return this;
    }

    public FileResponse header(String name, String value) {
        this.headers.put(name, value);
        return this;
    }

    public FileResponse cacheControl(String cacheControl) {
        this.headers.put("Cache-Control", cacheControl);
        return this;
    }

    public FileResponse disableRangeRequests() {
        this.rangeEnabled = false;
        return this;
    }

    public Path getFilePath() {
        return this.filePath;
    }

    public InputStream getInputStream() {
        return this.inputStream;
    }

    public String getFileName() {
        return this.fileName;
    }

    public String getContentType() {
        return this.contentType;
    }

    public long getContentLength() {
        return this.contentLength;
    }

    public boolean isAttachment() {
        return this.attachment;
    }

    public boolean isRangeEnabled() {
        return this.rangeEnabled;
    }

    public Map<String, String> getHeaders() {
        return Collections.unmodifiableMap(this.headers);
    }
}
