package com.cyecize.summer.areas.template;

import com.cyecize.solet.SoletConfigImpl;
import com.cyecize.solet.SoletConstants;
import com.cyecize.summer.areas.routing.exceptions.ViewNotFoundException;
import com.cyecize.summer.areas.security.models.Principal;
import com.cyecize.summer.areas.template.services.Java25SafeJtwigReflection;
import com.cyecize.summer.areas.template.services.TemplateRenderingTwigService;
import com.cyecize.summer.areas.validation.models.RedirectedBindingResult;
import com.cyecize.summer.common.models.Model;
import org.jtwig.JtwigModel;
import org.jtwig.JtwigTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JtwigJava25RenderingTest {

    public interface TemplateGreetingProxy {
        String getGreeting();
    }

    @Test
    void jtwigRendersTemplateCollectionsLocalDateTimeAndJdkProxiesOnJava25(@TempDir Path tempDir) throws Exception {
        Java25SafeJtwigReflection.install();

        // Create a JDK dynamic proxy implementing both an app interface and a java.base interface
        // (forces placement in synthetic module jdk.proxyN on Java 17/21/25!)
        Object jdkProxy = Proxy.newProxyInstance(
                JtwigJava25RenderingTest.class.getClassLoader(),
                new Class<?>[]{TemplateGreetingProxy.class, Supplier.class},
                (p, method, args) -> switch (method.getName()) {
                    case "getGreeting" -> "ProxyHello";
                    case "get" -> "SuppliedVal";
                    default -> null;
                }
        );

        Path templateFile = tempDir.resolve("hello.twig");
        Files.writeString(
                templateFile,
                "Hello {{ name }}! Proxy={{ px.greeting }}/{{ px.get() }} Date={{ dt.format(fmt) }} Size={{ items.size() }} Items={% for i in items %}[{{ i }}]{% endfor %} Joined={{ join(items, ',') }}",
                StandardCharsets.UTF_8
        );

        JtwigTemplate template = JtwigTemplate.fileTemplate(templateFile.toFile());
        JtwigModel model = JtwigModel.newModel()
                .with("name", "Javache 1.4")
                .with("px", jdkProxy)
                .with("dt", LocalDateTime.of(2026, 12, 19, 14, 30))
                .with("fmt", DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                .with("items", Collections.unmodifiableList(List.of("A", "B", "C")));

        String rendered = template.render(model);
        assertEquals("Hello Javache 1.4! Proxy=ProxyHello/SuppliedVal Date=2026-12-19 14:30 Size=3 Items=[A][B][C] Joined=A,B,C", rendered);
    }

    @Test
    void twigAutoEscapeConfigEscapesHtmlAndBlocksSymlinkEscape(@TempDir Path tempDir) throws Exception {
        Path templatesDir = tempDir.resolve("templates");
        Files.createDirectories(templatesDir);
        Files.writeString(templatesDir.resolve("xss.twig"), "Safe={{ input }}|Raw={{ input|raw }}", StandardCharsets.UTF_8);

        // Symlink inside templates/ pointing to a secret file outside templates/
        Path outsideSecret = tempDir.resolve("secret.txt");
        Files.writeString(outsideSecret, "TOP-SECRET", StandardCharsets.UTF_8);
        Path symlink = templatesDir.resolve("escape.twig");
        Files.createSymbolicLink(symlink, outsideSecret);

        SoletConfigImpl cfg = new SoletConfigImpl();
        cfg.setAttribute(SoletConstants.SOLET_CFG_WORKING_DIR, tempDir.toString());
        cfg.setAttribute("summer.templates.autoEscape", "html");

        TemplateRenderingTwigService svc = new TemplateRenderingTwigService(
                cfg, null, new Principal(), new RedirectedBindingResult(null));
        svc.initialize(null);

        Model model = new Model();
        model.addAttribute("input", "<script>alert(1)</script>");
        String rendered = svc.render("xss.twig", model);
        assertEquals("Safe=&lt;script&gt;alert(1)&lt;/script&gt;|Raw=<script>alert(1)</script>", rendered);

        assertThrows(ViewNotFoundException.class, () -> svc.render("escape.twig", new Model()));
    }
}
