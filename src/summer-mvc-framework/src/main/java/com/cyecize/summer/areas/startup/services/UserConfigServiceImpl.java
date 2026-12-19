package com.cyecize.summer.areas.startup.services;

import com.cyecize.solet.SoletConfig;
import com.cyecize.solet.SoletConstants;
import com.cyecize.solet.SoletLogger;
import com.cyecize.summer.areas.startup.exceptions.ConfigurationMissingException;
import com.cyecize.summer.areas.startup.util.JavacheConfigServiceUtils;
import com.cyecize.summer.constants.IocConstants;
import com.cyecize.summer.utils.EnvVariableUtils;
import com.cyecize.summer.utils.PathUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UserConfigServiceImpl implements UserConfigService {

    private final SoletConfig soletConfig;

    private final Map<String, Object> javacheConfig;

    private final SoletLogger soletLogger;

    private Map<String, String> config;

    public UserConfigServiceImpl(SoletConfig soletConfig, Map<String, Object> javacheConfig) {
        this.soletConfig = soletConfig;
        this.javacheConfig = javacheConfig;
        this.soletLogger = (SoletLogger) soletConfig.getAttribute(SoletConstants.SOLET_CONFIG_LOGGER);

        this.readConfig();
    }

    @Override
    public Map<String, String> getUserProvidedConfig() {
        return this.config;
    }

    private void readConfig() {
        this.config = new HashMap<>();

        final String configFilePath = PathUtils.appendPath(
                this.soletConfig.getAttribute(SoletConstants.SOLET_CFG_WORKING_DIR).toString(),
                IocConstants.PROPERTIES_FILE_NAME
        );

        final File configFile = new File(configFilePath);
        if (!configFile.exists()) {
            this.soletLogger.warning("Missing config file '%s'.", configFilePath);
            return;
        }

        this.readFile(configFile);

        JavacheConfigServiceUtils.overrideJavacheConfig(this.javacheConfig, this.config);
    }

    private void readFile(File file) {
        try (FileInputStream inputStream = new FileInputStream(file);
             BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {

            String line;
            while ((line = reader.readLine()) != null) {
                final String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                    continue;
                }

                final int delimiterIndex = line.indexOf('=');
                if (delimiterIndex == -1) {
                    continue;
                }

                final String key = line.substring(0, delimiterIndex).trim();

                final String valFromEnv = EnvVariableUtils.getEnvVariable(key);
                final String value;
                if (valFromEnv != null) {
                    value = valFromEnv;
                } else {
                    value = delimiterIndex == line.length() - 1
                            ? null
                            : line.substring(delimiterIndex + 1).trim();
                }

                this.config.put(key, this.parseValue(value));
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private String parseValue(String value) {
        if (value == null) {
            return null;
        }
        final String placeholdersRegex = "\\$\\{(?<source>[a-zA-Z0-9_]+)\\.(?<key>[a-zA-Z0-9_.-]+)\\}";
        final Pattern placeholdersPattern = Pattern.compile(placeholdersRegex);

        final Matcher matcher = placeholdersPattern.matcher(value);
        final StringBuilder result = new StringBuilder();

        while (matcher.find()) {
            final String source = matcher.group("source");
            final String key = matcher.group("key");

            if (source.equalsIgnoreCase("env")) {
                final String envValue = EnvVariableUtils.getEnvVariable(key);
                if (envValue == null) {
                    throw new ConfigurationMissingException(String.format(
                            "Could not find environment variable with name '%s'.", key
                    ));
                }
                matcher.appendReplacement(result, Matcher.quoteReplacement(envValue));
            } else {
                throw new ConfigurationMissingException(String.format(
                        "Unable to parse value '%s'! Source '%s' is incorrect!", value, source
                ));
            }
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
