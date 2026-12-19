package com.cyecize.solet;

import com.cyecize.http.Http1ResponseWriter;
import com.cyecize.http.HttpRequest;
import com.cyecize.http.HttpResponse;
import com.cyecize.http.HttpStatus;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link OutputStream} wrapper for writing HTTP response bodies directly to the client stream.
 * <p>
 * Automatically commits HTTP status line and headers (including any registered
 * {@code beforeHeadersCommit} hooks such as session cookies) on the first write, enforces HTTP/1.1
 * framing ({@code Content-Length} for buffered responses or {@code Transfer-Encoding: chunked} for
 * unknown-length streaming responses), and suppresses body bytes for {@code HEAD}, {@code 204},
 * and {@code 304} responses.
 */
public class SoletOutputStream extends OutputStream {

    private final OutputStream clientOutputStream;

    private final HttpResponse response;

    private final HttpRequest request;

    private final List<Runnable> beforeHeadersCommitHooks = new ArrayList<>();

    private boolean isDirty = false;

    private boolean chunked = false;

    private boolean suppressBody = false;

    private boolean finished = false;

    SoletOutputStream(OutputStream clientOutputStream, HttpResponse response) {
        this(clientOutputStream, response, null);
    }

    SoletOutputStream(OutputStream clientOutputStream, HttpResponse response, HttpRequest request) {
        this.clientOutputStream = clientOutputStream;
        this.response = response;
        this.request = request;
    }

    /**
     * Registers a hook executed right before response headers are committed to the wire.
     * Used by Broccolina to attach session cookies even when a solet streams directly.
     */
    public void addBeforeHeadersCommit(Runnable hook) {
        if (hook != null) {
            this.beforeHeadersCommitHooks.add(hook);
        }
    }

    /**
     * Commits a buffered response (headers + {@link HttpResponse#getContent()}) if headers
     * have not yet been written. Safe to call after streaming (becomes a no-op except flushing).
     */
    public void write() throws IOException {
        if (this.isDirty) {
            this.finish();
            return;
        }

        this.runBeforeCommitHooks();
        this.isDirty = true;
        this.finished = true;
        Http1ResponseWriter.INSTANCE.writeResponse(this.request, this.response, this.clientOutputStream);
    }

    @Override
    public void write(int b) throws IOException {
        this.write(new byte[]{(byte) b}, 0, 1);
    }

    @Override
    public void write(byte[] b) throws IOException {
        this.write(b, 0, b.length);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        if (b == null) {
            throw new NullPointerException("Buffer must not be null.");
        }
        if (off < 0 || len < 0 || off + len > b.length) {
            throw new IndexOutOfBoundsException();
        }

        this.commitStreamingHeadersIfNeeded();

        if (this.suppressBody || len == 0) {
            return;
        }

        if (this.chunked) {
            Http1ResponseWriter.writeChunk(this.clientOutputStream, b, off, len);
        } else {
            this.clientOutputStream.write(b, off, len);
        }
    }

    @Override
    public void flush() throws IOException {
        this.clientOutputStream.flush();
    }

    /**
     * Completes any active chunked transfer encoding and flushes the stream without closing
     * the underlying client socket (preserving HTTP/1.1 Keep-Alive).
     */
    public void finish() throws IOException {
        if (this.finished) {
            return;
        }
        this.finished = true;
        if (this.chunked && !this.suppressBody) {
            Http1ResponseWriter.writeFinalChunk(this.clientOutputStream);
        } else {
            this.clientOutputStream.flush();
        }
    }

    /**
     * Flushes and finalizes this response stream without closing the underlying TCP connection.
     */
    @Override
    public void close() throws IOException {
        if (!this.isDirty) {
            this.write();
        } else {
            this.finish();
        }
    }

    public boolean isDirty() {
        return this.isDirty;
    }

    public boolean isChunked() {
        return this.chunked;
    }

    private void commitStreamingHeadersIfNeeded() throws IOException {
        if (this.isDirty) {
            return;
        }

        this.runBeforeCommitHooks();

        if (this.response.getStatusCode() == null) {
            this.response.setStatusCode(HttpStatus.OK);
        }

        final boolean statusForbidsBody = Http1ResponseWriter.isBodyForbiddenByStatus(this.response.getStatusCode());
        final boolean headRequest = Http1ResponseWriter.isHeadRequest(this.request);
        this.suppressBody = statusForbidsBody || headRequest;

        final boolean hasContentLength = Http1ResponseWriter.hasHeader(this.response, "Content-Length");
        final boolean hasTransferEncoding = Http1ResponseWriter.hasHeader(this.response, "Transfer-Encoding");

        if (!statusForbidsBody && !hasContentLength && !hasTransferEncoding) {
            final String protocol = this.request != null ? this.request.getProtocol() : "HTTP/1.1";
            if ("HTTP/1.1".equalsIgnoreCase(protocol)) {
                this.response.addHeader("Transfer-Encoding", "chunked");
                this.chunked = true;
            } else {
                this.response.addHeader("Connection", "close");
            }
        } else if (hasTransferEncoding) {
            final String te = this.response.getHeader("Transfer-Encoding");
            if (te != null && te.toLowerCase().contains("chunked")) {
                this.chunked = true;
            }
        }

        this.isDirty = true;
        Http1ResponseWriter.INSTANCE.writeHeaders(this.request, this.response, this.clientOutputStream);

        final byte[] bufferedBody = this.response.getContent();
        if (!this.suppressBody && bufferedBody != null && bufferedBody.length > 0) {
            if (this.chunked) {
                Http1ResponseWriter.writeChunk(this.clientOutputStream, bufferedBody, 0, bufferedBody.length);
            } else {
                this.clientOutputStream.write(bufferedBody);
            }
        }
    }

    private void runBeforeCommitHooks() {
        for (Runnable hook : this.beforeHeadersCommitHooks) {
            hook.run();
        }
    }
}
