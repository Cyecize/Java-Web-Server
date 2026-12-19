package com.cyecize.summer.areas.routing.utils;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PathFormatter {

    /**
     * Matches {@code {varName}} and catch-all {@code {*varName}} placeholders
     * supporting letters, digits, and underscores in variable names.
     */
    private static final Pattern PATH_PARAMETER_PATTERN = Pattern.compile("\\{(\\*?)([a-zA-Z][a-zA-Z0-9_]*)\\}");

    public PathFormatter() {
    }

    /**
     * Converts a route pattern containing {@code {var}} or {@code {*wildcard}} placeholders into
     * a regex string and records the mapping from declared variable name to Java regex named group.
     */
    public FormattedPath parsePath(String path) {
        final Matcher matcher = PATH_PARAMETER_PATTERN.matcher(path);
        final StringBuilder result = new StringBuilder();
        final Map<String, String> variableToGroupName = new LinkedHashMap<>();
        boolean hasWildcard = false;
        int groupIndex = 0;

        while (matcher.find()) {
            final boolean isWildcard = "*".equals(matcher.group(1));
            final String variableName = matcher.group(2);
            final String groupName = isValidRegexGroupName(variableName) && !variableToGroupName.containsValue(variableName)
                    ? variableName
                    : "g" + (groupIndex++);
            variableToGroupName.put(variableName, groupName);

            final String groupRegex;
            if (isWildcard) {
                hasWildcard = true;
                groupRegex = "(?<" + groupName + ">.*)";
            } else {
                groupRegex = "(?<" + groupName + ">[^/]+)";
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(groupRegex));
        }
        matcher.appendTail(result);

        String formatted = result.toString();
        if (formatted.endsWith("/")) {
            formatted += "?";
        } else {
            formatted += "/?";
        }

        return new FormattedPath("^" + formatted + "$", Collections.unmodifiableMap(variableToGroupName), hasWildcard);
    }

    /**
     * Backwards-compatible helper returning only the regex string.
     */
    public String formatPath(String path) {
        return this.parsePath(path).regex();
    }

    private static boolean isValidRegexGroupName(String name) {
        if (name == null || name.isEmpty() || !Character.isLetter(name.charAt(0))) {
            return false;
        }
        for (int i = 1; i < name.length(); i++) {
            final char c = name.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) {
                return false;
            }
        }
        return true;
    }

    public record FormattedPath(String regex, Map<String, String> variableToGroupName, boolean hasWildcard) {
    }
}
