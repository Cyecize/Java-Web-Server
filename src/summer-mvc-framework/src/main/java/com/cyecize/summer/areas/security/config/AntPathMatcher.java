package com.cyecize.summer.areas.security.config;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Pattern;

/**
 * Compiles Ant-style URL matchers ({@code /api/**}, {@code /admin/*}, {@code /users/?/profile},
 * exact paths) into safe anchored {@link Pattern}s with path normalization.
 */
public final class AntPathMatcher {

    private AntPathMatcher() {
    }

    public static boolean matches(String antPattern, String path) {
        return compile(antPattern).matcher(normalizePath(path)).matches();
    }

    public static Pattern compile(String antPattern) {
        if (antPattern == null || antPattern.isBlank() || "/**".equals(antPattern.trim())) {
            return Pattern.compile("^/.*$");
        }
        final String normalized = normalizePath(antPattern);
        final StringBuilder regex = new StringBuilder("^");
        int i = 0;
        while (i < normalized.length()) {
            final char c = normalized.charAt(i);
            if (c == '*') {
                if (i + 1 < normalized.length() && normalized.charAt(i + 1) == '*') {
                    // Handle /** at end or /**/ in middle so /api/** matches both /api and /api/a/b
                    if (i > 0 && normalized.charAt(i - 1) == '/' && i + 2 == normalized.length()) {
                        regex.setLength(regex.length() - 1); // remove preceding '/'
                        regex.append("(?:/.*)?");
                    } else {
                        regex.append(".*");
                    }
                    i += 2;
                    continue;
                }
                regex.append("[^/]*");
            } else if (c == '?') {
                regex.append("[^/]");
            } else if ("\\.^$|+()[]{}".indexOf(c) >= 0) {
                regex.append('\\').append(c);
            } else {
                regex.append(c);
            }
            i++;
        }
        regex.append("/?$");
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
    }

    public static String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "/";
        }
        final String slashNormalized = rawPath.trim().replace('\\', '/');
        final Deque<String> segments = new ArrayDeque<>();
        int start = 0;
        final int len = slashNormalized.length();
        while (start < len) {
            int end = slashNormalized.indexOf('/', start);
            if (end < 0) {
                end = len;
            }
            if (end > start) {
                final String seg = slashNormalized.substring(start, end);
                if ("..".equals(seg)) {
                    if (!segments.isEmpty()) {
                        segments.removeLast();
                    }
                } else if (!".".equals(seg)) {
                    segments.addLast(seg);
                }
            }
            start = end + 1;
        }
        if (segments.isEmpty()) {
            return "/";
        }
        return "/" + String.join("/", segments);
    }
}
