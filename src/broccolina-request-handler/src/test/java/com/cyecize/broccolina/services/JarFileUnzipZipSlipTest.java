package com.cyecize.broccolina.services;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class JarFileUnzipZipSlipTest {

    @Test
    void zipSlipEntryIsBlockedAndNeverWritesOutsideDestination(@TempDir Path tempDir) throws Exception {
        File maliciousJar = tempDir.resolve("evil.jar").toFile();
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(maliciousJar))) {
            jos.putNextEntry(new JarEntry("../../escaped.txt"));
            jos.write("pwned".getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }

        Path dest = tempDir.resolve("extracted/app");
        JarFileUnzipServiceImpl unzip = new JarFileUnzipServiceImpl();

        IOException ex = assertThrows(IOException.class,
                () -> unzip.unzipJar(maliciousJar, true, dest.toString()));
        assertTrue(ex.getMessage().contains("Zip Slip"));
        assertFalse(Files.exists(tempDir.resolve("escaped.txt")));
    }

    @Test
    void validJarExtractsCleanly(@TempDir Path tempDir) throws Exception {
        File goodJar = tempDir.resolve("good.jar").toFile();
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(goodJar))) {
            jos.putNextEntry(new JarEntry("classes/hello.txt"));
            jos.write("hello-javache".getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }

        Path dest = tempDir.resolve("out");
        JarFileUnzipServiceImpl unzip = new JarFileUnzipServiceImpl();
        unzip.unzipJar(goodJar, false, dest.toString());

        assertEquals("hello-javache", Files.readString(dest.resolve("classes/hello.txt")));
    }
}
