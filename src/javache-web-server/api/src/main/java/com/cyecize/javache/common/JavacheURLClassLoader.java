package com.cyecize.javache.common;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * URLClassLoader subclass exposing {@link #addURL(URL)} publicly without reflective
 * {@code setAccessible(true)} hacks (Java 17–25 JPMS compatible).
 */
public class JavacheURLClassLoader extends URLClassLoader {

    public JavacheURLClassLoader(URL[] urls) {
        super(urls);
    }

    public JavacheURLClassLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    @Override
    public void addURL(URL url) {
        super.addURL(url);
    }
}
