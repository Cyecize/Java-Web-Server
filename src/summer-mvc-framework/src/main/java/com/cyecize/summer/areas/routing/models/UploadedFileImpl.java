package com.cyecize.summer.areas.routing.models;

import com.cyecize.http.MultipartFile;
import com.cyecize.summer.areas.routing.interfaces.UploadedFile;
import com.cyecize.summer.areas.validation.annotations.RejectedValueExclude;
import com.cyecize.summer.utils.PathUtils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

@RejectedValueExclude
public class UploadedFileImpl implements UploadedFile {

    private static final String FILE_IS_NULL_MSG = "File is null";

    private final String assetsDir;

    private final MultipartFile multipartFile;

    public UploadedFileImpl(String assetsFir, MultipartFile memoryFile) {
        this.assetsDir = assetsFir;
        this.multipartFile = memoryFile;
    }

    @Override
    public String save(String relativePath) throws IOException {
        if (this.multipartFile == null) {
            throw new IOException(FILE_IS_NULL_MSG);
        }

        final String name = this.multipartFile.getFieldName() + "_" + UUID.randomUUID()
                + this.getFileExtension(this.multipartFile.getFileName());

        return this.save(relativePath, name);
    }

    @Override
    public String save(String relativePath, String fileName) throws IOException {
        return this.save(relativePath, fileName, true);
    }

    @Override
    public String save(String relativePath, String fileName, boolean overwrite) throws IOException {
        if (this.multipartFile == null) {
            throw new IOException(FILE_IS_NULL_MSG);
        }

        final File canonicalAssetsRoot = new File(this.assetsDir).getCanonicalFile();
        final String pathToFile = PathUtils.appendPath(
                this.assetsDir,
                relativePath
        );

        final File dirs = new File(pathToFile).getCanonicalFile();
        if (!dirs.toPath().startsWith(canonicalAssetsRoot.toPath())) {
            throw new IOException("Invalid upload target path outside assets directory: " + relativePath);
        }
        Files.createDirectories(dirs.toPath());

        fileName = fileName.replaceAll("\\\\", "").replaceAll("/", "");

        final File file = new File(dirs, fileName).getCanonicalFile();
        final Path targetPath = file.toPath();
        if (!targetPath.startsWith(canonicalAssetsRoot.toPath())) {
            throw new IOException("Invalid upload file path outside assets directory: " + fileName);
        }
        final String fullPath = file.getCanonicalPath();

        if (overwrite) {
            try (InputStream is = this.multipartFile.getInputStream()) {
                Files.copy(is, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } else {
            try (InputStream is = this.multipartFile.getInputStream();
                 OutputStream os = Files.newOutputStream(targetPath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                is.transferTo(os);
            } catch (FileAlreadyExistsException ignored) {
                return fullPath;
            }
        }

        return fullPath;
    }

    @Override
    public MultipartFile getUploadedFile() {
        return this.multipartFile;
    }

    private String getFileExtension(String fileName) {
        if (fileName == null) {
            return "";
        }
        final int idx = fileName.lastIndexOf('.');
        return idx >= 0 ? fileName.substring(idx) : "";
    }
}
