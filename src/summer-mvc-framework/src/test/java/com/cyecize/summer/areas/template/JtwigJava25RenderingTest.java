package com.cyecize.summer.areas.template;

import org.jtwig.JtwigModel;
import org.jtwig.JtwigTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JtwigJava25RenderingTest {

    @Test
    void jtwigRendersTemplateCollectionsAndLocalDateTimeOnJava25(@TempDir Path tempDir) throws Exception {
        Path templateFile = tempDir.resolve("hello.twig");
        Files.writeString(
                templateFile,
                "Hello {{ name }}! Date={{ dt.format(fmt) }} Items={% for i in items %}[{{ i }}]{% endfor %} Joined={{ join(items, ',') }}",
                StandardCharsets.UTF_8
        );

        JtwigTemplate template = JtwigTemplate.fileTemplate(templateFile.toFile());
        JtwigModel model = JtwigModel.newModel()
                .with("name", "Javache 1.4")
                .with("dt", LocalDateTime.of(2026, 12, 19, 14, 30))
                .with("fmt", DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                .with("items", List.of("A", "B", "C"));

        String rendered = template.render(model);
        assertEquals("Hello Javache 1.4! Date=2026-12-19 14:30 Items=[A][B][C] Joined=A,B,C", rendered);
    }
}
