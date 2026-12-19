package com.cyecize.summer.areas.validation.exceptions;

public class ObjectBindingException extends RuntimeException {
    public ObjectBindingException(String message) {
        super(message);
    }

    public ObjectBindingException(String message, Throwable cause) {
        super(message, cause);
    }
}
