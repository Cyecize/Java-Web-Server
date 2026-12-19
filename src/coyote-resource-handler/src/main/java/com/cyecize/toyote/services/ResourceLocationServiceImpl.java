package com.cyecize.toyote.services;

import com.cyecize.ioc.annotations.Autowired;
import com.cyecize.ioc.annotations.PostConstruct;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.javache.JavacheConfigValue;
import com.cyecize.javache.common.PathUtils;
import com.cyecize.javache.services.JavacheConfigService;
import com.cyecize.toyote.exceptions.ResourceNotFoundException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Service
public class ResourceLocationServiceImpl implements ResourceLocationService {

    private static final String RESOURCE_NOT_FOUND_FORMAT = "Resource \"%s\" not found!";

    private final JavacheConfigService configService;

    private final AppNameCollectService appNameCollectService;

    private final List<String> appNames;

    private final List<String> extraStaticDirs;

    private String pathToAssetsRootFormat;

    private String pathToWebappsRootFormat;

    private boolean directoryIndexEnabled = true;

    @Autowired
    public ResourceLocationServiceImpl(AppNameCollectService appNameCollectService, JavacheConfigService configService) {
        this.configService = configService;
        this.appNameCollectService = appNameCollectService;
        this.appNames = new ArrayList<>();
        this.extraStaticDirs = new ArrayList<>();
    }

    @PostConstruct
    public void init() {
        this.appNames.addAll(this.appNameCollectService.getApplicationNames());
        this.initDirectories();
        final Object dirIdx = this.configService.getConfigParam(JavacheConfigValue.ENABLE_DIRECTORY_INDEX);
        this.directoryIndexEnabled = dirIdx == null || Boolean.TRUE.equals(dirIdx);

        final String staticDirsCfg = this.configService.getConfigParamString(JavacheConfigValue.STATIC_RESOURCE_DIRS);
        if (staticDirsCfg != null && !staticDirsCfg.isBlank()) {
            for (String dir : staticDirsCfg.split(",")) {
                final String trimmed = dir.trim();
                if (!trimmed.isEmpty()) {
                    this.extraStaticDirs.add(trimmed);
                }
            }
        }
    }

    /**
     * Looks for a resource in the webapps, assets, or configured {@code STATIC_RESOURCE_DIRS}
     * with strict canonical-path confinement. Supports optional {@code index.html} directory resolution.
     */
    @Override
    public File locateResource(String requestURL) throws ResourceNotFoundException {
        if (requestURL == null || requestURL.contains("\0")) {
            throw new ResourceNotFoundException(String.format(RESOURCE_NOT_FOUND_FORMAT, requestURL));
        }

        final String currentRequestAppName = this.getAppNameForRequest(requestURL);
        final String relativeUrl = this.stripLeadingAppPrefix(requestURL, currentRequestAppName);
        final String appSegment = PathUtils.trimAllSlashes(currentRequestAppName);

        final File file = this.searchRoots(appSegment, relativeUrl, this.directoryIndexEnabled);
        if (file != null) {
            return file;
        }

        throw new ResourceNotFoundException(String.format(RESOURCE_NOT_FOUND_FORMAT, requestURL));
    }

    @Override
    public File locateSpaIndex(String requestURL, String spaIndexFile) {
        if (spaIndexFile == null || spaIndexFile.isBlank() || spaIndexFile.contains("\0")) {
            return null;
        }
        final String currentRequestAppName = this.getAppNameForRequest(requestURL != null ? requestURL : "/");
        final String appSegment = PathUtils.trimAllSlashes(currentRequestAppName);
        return this.searchRoots(appSegment, spaIndexFile, false);
    }

    private File searchRoots(String appSegment, String relativeUrl, boolean allowDirectoryIndex) {
        final String webappsRoot = String.format(this.pathToWebappsRootFormat, appSegment);
        final String assetsRoot = String.format(this.pathToAssetsRootFormat, appSegment);

        File file = this.resolveConfinedFile(webappsRoot, relativeUrl, allowDirectoryIndex);
        if (file != null) {
            return file;
        }

        file = this.resolveConfinedFile(assetsRoot, relativeUrl, allowDirectoryIndex);
        if (file != null) {
            return file;
        }

        for (String extraRoot : this.extraStaticDirs) {
            file = this.resolveConfinedFile(extraRoot, relativeUrl, allowDirectoryIndex);
            if (file != null) {
                return file;
            }
        }

        return null;
    }

    private File resolveConfinedFile(String rootDirPath, String relativeUrl, boolean allowDirectoryIndex) {
        try {
            final File rootDir = new File(rootDirPath);
            if (!rootDir.exists() || !rootDir.isDirectory()) {
                return null;
            }
            final Path canonicalRoot = rootDir.getCanonicalFile().toPath();
            final String normalizedRel = relativeUrl.replace('\\', '/');
            final String trimmed = PathUtils.trimAllSlashes(normalizedRel);

            final Path candidate;
            if (trimmed.isEmpty()) {
                if (!allowDirectoryIndex) {
                    return null;
                }
                candidate = new File(canonicalRoot.toFile(), "index.html").getCanonicalFile().toPath();
            } else {
                final Path rawCandidate = new File(canonicalRoot.toFile(), trimmed).getCanonicalFile().toPath();
                if (!rawCandidate.startsWith(canonicalRoot)) {
                    return null;
                }
                if (rawCandidate.toFile().isDirectory()) {
                    if (!allowDirectoryIndex) {
                        return null;
                    }
                    candidate = new File(rawCandidate.toFile(), "index.html").getCanonicalFile().toPath();
                } else {
                    candidate = rawCandidate;
                }
            }

            if (!candidate.startsWith(canonicalRoot) || candidate.equals(canonicalRoot)) {
                return null;
            }
            final File resolved = candidate.toFile();
            return (resolved.exists() && resolved.isFile()) ? resolved : null;
        } catch (IOException ex) {
            return null;
        }
    }

    private String stripLeadingAppPrefix(String requestURL, String appName) {
        if (appName == null || appName.isEmpty()) {
            return requestURL;
        }
        final String cleanApp = PathUtils.trimAllSlashes(appName);
        if (cleanApp.isEmpty()) {
            return requestURL;
        }
        final String prefix = "/" + cleanApp;
        if (requestURL.equals(prefix)) {
            return "/";
        }
        if (requestURL.startsWith(prefix + "/")) {
            return requestURL.substring(prefix.length());
        }
        return requestURL;
    }

    private String getAppNameForRequest(String requestURL) {
        for (String appName : this.appNames) {
            final String cleanApp = PathUtils.trimAllSlashes(appName);
            if (cleanApp.isEmpty()) {
                continue;
            }
            final String prefix = "/" + cleanApp;
            if (requestURL.equals(prefix) || requestURL.startsWith(prefix + "/")) {
                return cleanApp;
            }
        }

        final String mainApp = this.configService.getConfigParamString(JavacheConfigValue.MAIN_APP_JAR_NAME);
        return mainApp != null ? mainApp : "";
    }

    private void initDirectories() {
        final String workingDir = this.configService.getConfigParamString(JavacheConfigValue.JAVACHE_WORKING_DIRECTORY);

        String pathToAssets = PathUtils.appendPath(
                workingDir,
                this.configService.getConfigParamString(JavacheConfigValue.ASSETS_DIR_NAME)
        );
        this.pathToAssetsRootFormat = PathUtils.appendPath(pathToAssets, "%s");

        String pathToWebApps = PathUtils.appendPath(
                workingDir,
                this.configService.getConfigParamString(JavacheConfigValue.WEB_APPS_DIR_NAME)
        );
        pathToWebApps = PathUtils.appendPath(pathToWebApps, "%s");
        pathToWebApps = PathUtils.appendPath(
                pathToWebApps,
                this.configService.getConfigParamString(JavacheConfigValue.APP_COMPILE_OUTPUT_DIR_NAME)
        );
        pathToWebApps = PathUtils.appendPath(
                pathToWebApps,
                this.configService.getConfigParamString(JavacheConfigValue.APP_RESOURCES_DIR_NAME)
        );
        this.pathToWebappsRootFormat = pathToWebApps;
    }
}
