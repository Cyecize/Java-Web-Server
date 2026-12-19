package com.cyecize.broccolina.services;

import com.cyecize.broccolina.utils.FileUtils;
import com.cyecize.ioc.annotations.Service;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

@Service
public class JarFileUnzipServiceImpl implements JarFileUnzipService {

    public JarFileUnzipServiceImpl() {
    }

    @Override
    public void unzipJar(File jarFile) throws IOException {
        this.unzipJar(jarFile, false);
    }

    @Override
    public void unzipJar(File jarFile, boolean overwriteExistingFiles) throws IOException {
        this.unzipJar(jarFile, overwriteExistingFiles, jarFile.getCanonicalPath().replace(".jar", ""));
    }

    @Override
    public void unzipJar(File jarFile, boolean overwriteExistingFiles, String outputDirectory) throws IOException {
        final String rootCanonicalPath = jarFile.getCanonicalPath();

        try (JarFile fileAsJarArchive = new JarFile(rootCanonicalPath)) {
            final Enumeration<JarEntry> jarEntries = fileAsJarArchive.entries();

            final File jarFolder = new File(outputDirectory).getCanonicalFile();
            final Path canonicalDestRoot = jarFolder.toPath();

            if (jarFolder.exists() && jarFolder.isDirectory() && overwriteExistingFiles) {
                this.deleteFolder(jarFolder);
            }

            if (!jarFolder.exists()) {
                jarFolder.mkdirs();
            }

            while (jarEntries.hasMoreElements()) {
                final JarEntry currentEntry = jarEntries.nextElement();

                final File currentEntryAsFile = new File(jarFolder, currentEntry.getName()).getCanonicalFile();
                if (!currentEntryAsFile.toPath().startsWith(canonicalDestRoot)) {
                    throw new IOException("Zip Slip attempt blocked for entry: " + currentEntry.getName());
                }

                if (currentEntry.isDirectory()) {
                    currentEntryAsFile.mkdirs();
                    continue;
                }

                if (currentEntryAsFile.exists()) {
                    try (InputStream existingFileInputStream = new FileInputStream(currentEntryAsFile);
                         InputStream jarFileInputStream = fileAsJarArchive.getInputStream(currentEntry)) {
                        if (FileUtils.filesMatch(jarFileInputStream, existingFileInputStream)) {
                            continue;
                        }
                    }
                } else {
                    final File parent = currentEntryAsFile.getParentFile();
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs();
                    }
                }

                try (OutputStream fileOutputStream = new FileOutputStream(currentEntryAsFile);
                     InputStream jarEntryInputStream = fileAsJarArchive.getInputStream(currentEntry)) {
                    jarEntryInputStream.transferTo(fileOutputStream);
                }
            }
        }
    }

    private void deleteFolder(File folder) {
        final File[] files = folder.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                deleteFolder(file);
            }
            file.delete();
        }
    }
}
