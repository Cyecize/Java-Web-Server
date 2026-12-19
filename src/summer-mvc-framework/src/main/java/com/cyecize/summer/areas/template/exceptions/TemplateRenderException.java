package com.cyecize.summer.areas.template.exceptions;

/**
 * Thrown when a template exists but fails during parsing or rendering (e.g., syntax error or runtime failure),
 * distinguishing real template bugs from missing views ({@code ViewNotFoundException}).
 */
public class TemplateRenderException extends RuntimeException {

    public TemplateRenderException(String message) {
        super(message);
    }

    public TemplateRenderException(String message, Throwable cause) {
        super(message, cause);
    }
}
