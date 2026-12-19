package com.cyecize.broccolina.services;

import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.api.IoC;
import com.cyecize.javache.api.JavacheComponent;
import com.cyecize.javache.common.PathUtils;
import com.cyecize.javache.common.ReflectionUtils;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.javache.services.LibraryLoadingService;
import com.cyecize.javache.services.LoggingService;
import com.cyecize.solet.HttpSolet;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@JavacheComponent
public class ApplicationScanningServiceImpl implements ApplicationScanningService {

    private final JarFileUnzipService jarFileUnzipService;

    private final JavacheConfigService configService;

    private final LoggingService loggingService;

    private final LibraryLoadingService libraryLoadingService;

    private final List<String> applicationNames;

    private final Map<String, List<Class<HttpSolet>>> soletClasses;

    private final String applicationsFolderPath;

    private final String compileOutputFolderName;

    private final String appLibFolderName;

    private final boolean skipExtractingAppsWithExistingFolder;

    @Autowired
    public ApplicationScanningServiceImpl(JarFileUnzipService jarFileUnzipService, JavacheConfigService configService,
                                          LoggingService loggingService, LibraryLoadingService libraryLoadingService) {
        this.jarFileUnzipService = jarFileUnzipService;
        this.configService = configService;
        this.loggingService = loggingService;
        this.libraryLoadingService = libraryLoadingService;

        this.applicationNames = new ArrayList<>();
        this.soletClasses = new HashMap<>();

        this.compileOutputFolderName = this.configService
                .getConfigParamString(JavacheConfigValue.APP_COMPILE_OUTPUT_DIR_NAME);

        this.applicationsFolderPath = this.getApplicationsFolderPath();

        this.appLibFolderName = this.configService
                .getConfigParamString(JavacheConfigValue.APPLICATION_DEPENDENCIES_FOLDER_NAME);

        this.skipExtractingAppsWithExistingFolder = this.configService.getConfigParam(
                JavacheConfigValue.BROCOLLINA_SKIP_EXTRACTING_IF_FOLDER_EXISTS,
                Boolean.class
        );
    }

    @Override
    public List<String> getApplicationNames() {
        return this.applicationNames;
    }

    /**
     * Starts scanning apps from javache's webapps folder.
     * Iterates over every jar file in the folder and for each jar file,
     * calls the jarUnzipService to extract the file.
     * Extracts the app name, and starts an application scan.
     * <p>
     * Returns map of application name and a list of solet classes.
     */
    @Override
    public Map<String, List<Class<HttpSolet>>> findSoletClasses() throws IOException {
        final File applicationsFolder = new File(this.applicationsFolderPath);

        if (applicationsFolder.exists() && applicationsFolder.isDirectory()) {
            final List<File> allJarFiles = Arrays.stream(Objects.requireNonNull(applicationsFolder.listFiles()))
                    .filter(this::isJarFile)
                    .collect(Collectors.toList());

            for (File applicationJarFile : allJarFiles) {
                final String appName = applicationJarFile.getName().replace(".jar", "");
                final String extractedJarFolderName = applicationJarFile.getCanonicalPath().replace(".jar", File.separator);

                if (!this.skipExtractingAppsWithExistingFolder || !Files.exists(Paths.get(extractedJarFolderName))) {
                    this.jarFileUnzipService.unzipJar(
                            applicationJarFile,
                            this.configService.getConfigParam(JavacheConfigValue.BROCCOLINA_FORCE_OVERWRITE_FILES, Boolean.class)
                    );
                }

                this.loadApplicationFromFolder(extractedJarFolderName, appName);
            }
        }

        return this.soletClasses;
    }

    /**
     * Loads application libraries.
     * Loads application classes.
     * Adds the application name to the applicationNames list.
     */
    private void loadApplicationFromFolder(String appRootFolderPath, String applicationName) throws IOException {
        final String classesRootFolderPath = PathUtils.appendPath(appRootFolderPath, this.compileOutputFolderName);
        final String librariesRootFolderPath = PathUtils.appendPath(appRootFolderPath, this.appLibFolderName);

        final File classesRootDirectory = new File(classesRootFolderPath);

        if (!classesRootDirectory.exists() || !classesRootDirectory.isDirectory()) {
            return;
        }

        final List<URL> appLibs = this.collectApplicationLibraries(librariesRootFolderPath);
        final URLClassLoader classLoader = this.createNewClassLoader(classesRootDirectory.getCanonicalPath(), appLibs);

        final Thread appThread = new Thread(() -> {
            try {
                final File[] rootChildren = classesRootDirectory.listFiles();
                if (rootChildren != null) {
                    for (File child : rootChildren) {
                        if ("META-INF".equals(child.getName())) {
                            continue;
                        }
                        this.loadClass(child, "", applicationName, classLoader);
                    }
                }
                this.applicationNames.add("/" + applicationName);
            } catch (ClassNotFoundException ex) {
                throw new RuntimeException(ex);
            }
        });

        appThread.setContextClassLoader(classLoader);

        appThread.start();
        try {
            appThread.join();
        } catch (InterruptedException e) {
            this.loggingService.printStackTrace(e);
        }
    }


    /**
     * Recursive method for loading classes, starts with empty packageName.
     * If the file is directory, iterate all files inside and call loadClass with the current file name
     * appended to the packageName.
     * <p>
     * If the file is file and the file name ends with .class, load it and check if the class
     * is assignable from {@link HttpSolet}. If it is, add it to the map of solet classes.
     */
    @SuppressWarnings("unchecked")
    private void loadClass(File currentFile, String packageName, String applicationName, URLClassLoader classLoader)
            throws ClassNotFoundException {
        if (currentFile.isDirectory()) {
            final File[] children = currentFile.listFiles();
            if (children != null) {
                for (File childFile : children) {
                    this.loadClass(childFile, packageName + currentFile.getName() + ".", applicationName, classLoader);
                }
            }
        } else {
            final String fileName = currentFile.getName();
            if (!fileName.endsWith(".class") || "module-info.class".equals(fileName) || "package-info.class".equals(fileName)) {
                return;
            }

            final String simpleName = fileName.substring(0, fileName.length() - ".class".length());
            final String className = packageName + simpleName;

            final Class<?> currentClassFile = Class.forName(className, false, classLoader);

            if (!currentClassFile.isInterface()
                    && !Modifier.isAbstract(currentClassFile.getModifiers())
                    && HttpSolet.class.isAssignableFrom(currentClassFile)) {
                this.soletClasses.computeIfAbsent(applicationName, k -> new ArrayList<>())
                        .add((Class<HttpSolet>) currentClassFile);
            }
        }
    }

    /**
     * Iterates the given directory's files and filters jar files
     * then returns a collection of URLs for each library.
     */
    private List<URL> collectApplicationLibraries(String librariesRootFolderPath) {
        final File libraryFolder = new File(librariesRootFolderPath);
        final List<URL> libraryURLs = new ArrayList<>(this.libraryLoadingService.getLibURLs().values());

        if (!libraryFolder.exists() || !libraryFolder.isDirectory()) {
            return libraryURLs;
        }

        Arrays.stream(Objects.requireNonNull(libraryFolder.listFiles()))
                .filter(this::isJarFile)
                .forEach(jf -> {
                    try {
                        libraryURLs.add(ReflectionUtils.createJarURL(jf.getCanonicalPath()));
                    } catch (IOException ignored) {
                    }
                });

        return libraryURLs;
    }

    private URLClassLoader createNewClassLoader(String canonicalPath, List<URL> urls) {
        try {
            urls.add(ReflectionUtils.createDirURL(canonicalPath));
            return new URLClassLoader(
                    urls.toArray(URL[]::new),
                    IoC.getApiClassLoader()
            );
        } catch (MalformedURLException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Checks if a file's name ends with .jar
     */
    private boolean isJarFile(File file) {
        return file.isFile() && file.getName().endsWith(".jar");
    }

    private String getApplicationsFolderPath() {
        return PathUtils.appendPath(
                this.configService.getConfigParamString(JavacheConfigValue.JAVACHE_WORKING_DIRECTORY),
                this.configService.getConfigParamString(JavacheConfigValue.WEB_APPS_DIR_NAME)
        );
    }
}
