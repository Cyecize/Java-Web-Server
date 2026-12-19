package com.cyecize.toyote.exceptions;

import com.cyecize.http.HttpStatus;

public class CannotParseRequestException extends RuntimeException {

    private final HttpStatus status;

    private final boolean emptyConnection;

    public CannotParseRequestException(String message) {
        this(message, HttpStatus.BAD_REQUEST, null, false);
    }

    public CannotParseRequestException(String message, Throwable cause) {
        this(message, HttpStatus.BAD_REQUEST, cause, false);
    }

    public CannotParseRequestException(String message, HttpStatus status) {
        this(message, status, null, false);
    }

    public CannotParseRequestException(String message, HttpStatus status, Throwable cause) {
        this(message, status, cause, false);
    }

    private CannotParseRequestException(String message, HttpStatus status, Throwable cause, boolean emptyConnection) {
        super(message, cause);
        this.status = status != null ? status : HttpStatus.BAD_REQUEST;
        this.emptyConnection = emptyConnection;
    }

    public static CannotParseRequestException emptyConnection() {
        return new CannotParseRequestException("Client closed connection without sending a request.", HttpStatus.BAD_REQUEST, null, true);
    }

    public HttpStatus getStatus() {
        return this.status;
    }

    public boolean isEmptyConnection() {
        return this.emptyConnection;
    }
}
