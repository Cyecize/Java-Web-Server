package com.cyecize.toyote.services;

import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.toyote.exceptions.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ResourceLocationPathTraversalTest {

    private static JavacheConfigService stubConfig(Map<String, Object> values) {
        return new JavacheConfigService() {
            @Override
            public void addConfigParam(JavacheConfigValue key, Object value) {
                values.put(key.name(), value);
            }

            @Override
            public void addConfigParam(String key, Object value) {
                values.put(key, value);
            }

            @Override
            public Map<String, Object> getConfigParams() {
                return values;
            }

            @Override
            public <T> T getConfigParam(String key, Class<T> type) {
                return type.cast(values.get(key));
            }

            @Override
            public <T> T getConfigParam(JavacheConfigValue key, Class<T> type) {
                return type.cast(values.get(key.name()));
            }

            @Override
            public Object getConfigParam(JavacheConfigValue key) {
                return values.get(key.name());
            }

            @Override
            public String getConfigParamString(String key) {
                Object v = values.get(key);
                return v == null ? "" : v.toString();
            }

            @Override
            public String getConfigParamString(JavacheConfigValue key) {
                return this.getConfigParamString(key.name());
            }

            @Override
            public List<String> getRequestHandlerPriority() {
                return List.of();
            }
        };
    }

    @Test
    void standaloneRootTraversalBypassAndDotDotAreBlocked(@TempDir Path workDir) throws Exception {
        // Standalone layout: webapps/ROOT/classes/application.properties (secret!)
        //                    webapps/ROOT/classes/webapp/css/site.css (public)
        Path classesDir = workDir.resolve("webapps/ROOT/classes");
        Path webappDir = classesDir.resolve("webapp");
        Files.createDirectories(webappDir.resolve("css"));
        Files.writeString(classesDir.resolve("application.properties"), "db.password=SUPER_SECRET");
        Files.writeString(webappDir.resolve("css/site.css"), "body { color: black; }");
        Files.createDirectories(workDir.resolve("assets/ROOT"));
        Files.writeString(workDir.resolve("assets/ROOT/logo.txt"), "logo");

        Map<String, Object> cfg = new HashMap<>();
        cfg.put(JavacheConfigValue.JAVACHE_WORKING_DIRECTORY.name(), workDir.toString());
        cfg.put(JavacheConfigValue.WEB_APPS_DIR_NAME.name(), "webapps");
        cfg.put(JavacheConfigValue.ASSETS_DIR_NAME.name(), "assets");
        cfg.put(JavacheConfigValue.APP_COMPILE_OUTPUT_DIR_NAME.name(), "classes");
        cfg.put(JavacheConfigValue.APP_RESOURCES_DIR_NAME.name(), "webapp");
        cfg.put(JavacheConfigValue.MAIN_APP_JAR_NAME.name(), "ROOT");

        ResourceLocationServiceImpl locator = new ResourceLocationServiceImpl(() -> List.of("ROOT"), stubConfig(cfg));
        locator.init();

        // Legitimate files still resolve
        File css = locator.locateResource("/css/site.css");
        assertEquals("site.css", css.getName());
        File asset = locator.locateResource("/logo.txt");
        assertEquals("logo.txt", asset.getName());

        // C2 standalone exploit payload: previously replaceFirst("/ROOT", "") collapsed
        // "/./ROOT./application.properties" into "/../application.properties" -> escaped webapp/!
        assertThrows(ResourceNotFoundException.class,
                () -> locator.locateResource("/./ROOT./application.properties"));

        // Direct traversal attempts must also be rejected
        assertThrows(ResourceNotFoundException.class,
                () -> locator.locateResource("/../application.properties"));
        assertThrows(ResourceNotFoundException.class,
                () -> locator.locateResource("/css/../../application.properties"));
        assertThrows(ResourceNotFoundException.class,
                () -> locator.locateResource("/..\\application.properties"));
    }
}
