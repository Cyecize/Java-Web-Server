package com.cyecize.javache.common;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;

public final class ReflectionUtils {

    public static void addJarFileToClassLoader(String canonicalPath, URLClassLoader classLoader) throws MalformedURLException {
        addUrlToClassLoader(createJarURL(canonicalPath), classLoader);
    }

    public static void addDirToClassLoader(String canonicalPath, URLClassLoader classLoader) throws MalformedURLException {
        addUrlToClassLoader(createDirURL(canonicalPath), classLoader);
    }

    public static URL createJarURL(String canonicalPath) throws MalformedURLException {
        final URI fileUri = new File(canonicalPath).toURI();
        return URI.create("jar:" + fileUri + "!/").toURL();
    }

    public static URL createDirURL(String canonicalPath) throws MalformedURLException {
        final File dir = new File(canonicalPath);
        final String uriStr = dir.toURI().toString();
        return URI.create(uriStr.endsWith("/") ? uriStr : uriStr + "/").toURL();
    }

    /**
     * Adds a URL to a {@link JavacheURLClassLoader}.
     */
    public static void addUrlToClassLoader(URL url, URLClassLoader classLoader) {
        if (classLoader instanceof JavacheURLClassLoader javacheClassLoader) {
            javacheClassLoader.addURL(url);
            return;
        }
        throw new UnsupportedOperationException(
                "Dynamic URL addition requires JavacheURLClassLoader on Java 17+: " + classLoader.getClass().getName()
        );
    }
}
