package com.cyecize.toyote.utils;

import java.util.HashMap;
import java.util.Map;

public class MultipartUtils {

    public static Map<String, String> parseContentDispositionString(String contentDispositionStr) {
        final Map<String, String> params = new HashMap<>();
        if (contentDispositionStr == null || contentDispositionStr.isEmpty()) {
            return params;
        }

        final String[] keyValuePairs = contentDispositionStr.split(";");
        for (String rawPair : keyValuePairs) {
            final String trimmed = rawPair.trim();
            final int eqIdx = trimmed.indexOf('=');
            if (eqIdx <= 0) {
                continue;
            }

            final String key = trimmed.substring(0, eqIdx).trim();
            String value = trimmed.substring(eqIdx + 1).trim();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }

            params.put(key, value);
        }

        return params;
    }
}
