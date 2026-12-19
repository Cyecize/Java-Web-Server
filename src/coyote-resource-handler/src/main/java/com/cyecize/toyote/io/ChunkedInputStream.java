package com.cyecize.toyote.io;

import com.cyecize.http.HttpStatus;
import com.cyecize.toyote.exceptions.CannotParseRequestException;
import com.cyecize.toyote.exceptions.RequestTooBigException;

import java.io.IOException;
import java.io.InputStream;

/**
 * RFC 9112 §7.1 compliant {@code Transfer-Encoding: chunked} decoding {@link InputStream}.
 * <p>
 * Enforces {@code maxRequestSize} cumulatively across all chunks, strips chunk extensions,
 * validates mandatory CRLF delimiters, consumes trailer headers, and does NOT close the
 * underlying socket stream so HTTP/1.1 Keep-Alive remains intact.
 */
public class ChunkedInputStream extends InputStream {

    private static final int MAX_CHUNK_SIZE_LINE_BYTES = 256;
    private static final int MAX_TRAILER_BYTES = 8192;

    private final InputStream delegate;

    private final long maxRequestSize;

    private long chunkRemaining = 0;

    private long totalBytesRead = 0;

    private boolean eof = false;

    private boolean needChunkCrlf = false;

    public ChunkedInputStream(InputStream delegate, long maxRequestSize) {
        this.delegate = delegate;
        this.maxRequestSize = maxRequestSize;
    }

    public long getTotalBytesRead() {
        return this.totalBytesRead;
    }

    public boolean isEof() {
        return this.eof;
    }

    @Override
    public int read() throws IOException {
        final byte[] single = new byte[1];
        final int n = this.read(single, 0, 1);
        return n == -1 ? -1 : (single[0] & 0xFF);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (b == null) {
            throw new NullPointerException("Buffer must not be null.");
        }
        if (off < 0 || len < 0 || off + len > b.length) {
            throw new IndexOutOfBoundsException();
        }
        if (len == 0) {
            return 0;
        }
        if (this.eof) {
            return -1;
        }

        while (this.chunkRemaining == 0) {
            if (this.needChunkCrlf) {
                this.consumeCrlf();
                this.needChunkCrlf = false;
            }
            final long nextChunkSize = this.readChunkSize();
            if (nextChunkSize == 0) {
                this.consumeTrailers();
                this.eof = true;
                return -1;
            }
            if (nextChunkSize > this.maxRequestSize - this.totalBytesRead) {
                throw new RequestTooBigException("Chunked request body exceeds max request size.",
                        this.totalBytesRead + nextChunkSize);
            }
            this.chunkRemaining = nextChunkSize;
            this.needChunkCrlf = true;
        }

        final int toRead = (int) Math.min(len, this.chunkRemaining);
        final int bytesRead = this.delegate.read(b, off, toRead);
        if (bytesRead == -1) {
            throw new CannotParseRequestException("Unexpected EOF while reading chunk data.", HttpStatus.BAD_REQUEST);
        }

        this.chunkRemaining -= bytesRead;
        this.totalBytesRead += bytesRead;
        return bytesRead;
    }

    /**
     * Drains any remaining chunk data and trailers so the underlying Keep-Alive connection
     * stays aligned on the next request boundary.
     */
    public void drainToEnd() throws IOException {
        final byte[] discard = new byte[4096];
        while (!this.eof) {
            if (this.read(discard, 0, discard.length) == -1) {
                break;
            }
        }
    }

    @Override
    public void close() {
        // Intentionally do NOT close underlying socket stream (Keep-Alive).
    }

    private long readChunkSize() throws IOException {
        final String line = this.readCrlfLine(MAX_CHUNK_SIZE_LINE_BYTES, "Chunk size line");
        final int semi = line.indexOf(';');
        final String sizeToken = (semi >= 0 ? line.substring(0, semi) : line).trim();
        if (sizeToken.isEmpty()) {
            throw new CannotParseRequestException("Empty chunk size in chunked request.", HttpStatus.BAD_REQUEST);
        }
        for (int i = 0; i < sizeToken.length(); i++) {
            final char c = sizeToken.charAt(i);
            final boolean isHex = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!isHex) {
                throw new CannotParseRequestException("Invalid hex digit in chunk size: " + sizeToken, HttpStatus.BAD_REQUEST);
            }
        }
        try {
            return Long.parseLong(sizeToken, 16);
        } catch (NumberFormatException ex) {
            throw new CannotParseRequestException("Chunk size overflow: " + sizeToken, HttpStatus.BAD_REQUEST, ex);
        }
    }

    private void consumeCrlf() throws IOException {
        final int cr = this.delegate.read();
        final int lf = this.delegate.read();
        if (cr != '\r' || lf != '\n') {
            throw new CannotParseRequestException("Missing CRLF after chunk payload.", HttpStatus.BAD_REQUEST);
        }
    }

    private void consumeTrailers() throws IOException {
        int trailerBytes = 0;
        while (true) {
            final String line = this.readCrlfLine(MAX_TRAILER_BYTES - trailerBytes, "Chunk trailer");
            if (line.isEmpty()) {
                return;
            }
            trailerBytes += line.length() + 2;
            if (trailerBytes > MAX_TRAILER_BYTES) {
                throw new CannotParseRequestException("Chunk trailers exceed maximum allowed size.",
                        HttpStatus.REQUEST_HEADER_FIELDS_TOO_LARGE);
            }
        }
    }

    private String readCrlfLine(int maxLen, String context) throws IOException {
        final StringBuilder sb = new StringBuilder();
        while (true) {
            final int b = this.delegate.read();
            if (b == -1) {
                throw new CannotParseRequestException("Unexpected EOF while reading " + context, HttpStatus.BAD_REQUEST);
            }
            if (b == '\r') {
                final int next = this.delegate.read();
                if (next != '\n') {
                    throw new CannotParseRequestException("Malformed CRLF in " + context, HttpStatus.BAD_REQUEST);
                }
                return sb.toString();
            }
            if (b == '\n') {
                throw new CannotParseRequestException("Bare LF not permitted in " + context, HttpStatus.BAD_REQUEST);
            }
            if (sb.length() >= maxLen) {
                throw new CannotParseRequestException(context + " exceeds maximum length.", HttpStatus.BAD_REQUEST);
            }
            sb.append((char) b);
        }
    }
}
