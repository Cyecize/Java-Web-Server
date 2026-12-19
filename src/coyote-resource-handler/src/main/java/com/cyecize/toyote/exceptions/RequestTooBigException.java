package com.cyecize.toyote.exceptions;

public class RequestTooBigException extends RuntimeException {

    private final long contentLength;

    public RequestTooBigException(String message, int contentLength) {
        this(message, (long) contentLength);
    }

    public RequestTooBigException(String message, long contentLength) {
        super(message);
        this.contentLength = contentLength;
    }

    public int getContentLength() {
        return (int) Math.min(Math.max(this.contentLength, 0L), Integer.MAX_VALUE);
    }

    public long getContentLengthLong() {
        return this.contentLength;
    }
}
