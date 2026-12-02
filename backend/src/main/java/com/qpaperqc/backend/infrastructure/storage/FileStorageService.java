package com.qpaperqc.backend.infrastructure.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

@Component
public class FileStorageService {

    private final Path baseDir;

    public FileStorageService(@Value("${app.storage.base-dir}") String baseDir) {
        this.baseDir = Path.of(baseDir);
    }

    /**
     * Stores the file under a generated UUID filename (never the client-supplied name) so
     * neither path traversal nor filename collisions are possible; only the extension is kept.
     */
    public StoredFile store(MultipartFile file, String subDirectory) {
        try {
            Path dir = baseDir.resolve(subDirectory);
            Files.createDirectories(dir);

            String filename = UUID.randomUUID() + extensionOf(file.getOriginalFilename());
            Path target = dir.resolve(filename);
            file.transferTo(target);

            return new StoredFile(subDirectory + "/" + filename, file.getContentType());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to store file", e);
        }
    }

    /** Same generated-filename convention as {@link #store}, for bytes not backed by a
     * {@link MultipartFile} (e.g. an in-memory cropped image). */
    public StoredFile storeBytes(byte[] content, String subDirectory, String extension) {
        try {
            Path dir = baseDir.resolve(subDirectory);
            Files.createDirectories(dir);

            String filename = UUID.randomUUID() + extension;
            Path target = dir.resolve(filename);
            Files.write(target, content);

            return new StoredFile(subDirectory + "/" + filename, null);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to store file", e);
        }
    }

    /** The one deliberate exception to this class's "always a random filename" rule: the *content*
     * here is always server-generated (a jumbled IDML copy), only the *name* is user-supplied text
     * a human explicitly asked to control — so it's sanitized, not discarded. Strips path
     * separators/`..`/control characters, replaces anything else unsafe with {@code _}, enforces
     * the given extension, caps length, and — as defense in depth beyond the character filter —
     * verifies the resolved path still resolves inside {@code subDirectory} before writing. */
    public StoredFile storeBytesWithName(byte[] content, String subDirectory, String desiredFilename, String requiredExtension) {
        try {
            Path dir = baseDir.resolve(subDirectory);
            Files.createDirectories(dir);

            String filename = sanitizeFilename(desiredFilename, requiredExtension);
            Path target = dir.resolve(filename).normalize();
            if (!target.getParent().equals(dir.normalize())) {
                throw new IllegalArgumentException("Invalid filename: " + desiredFilename);
            }
            if (Files.exists(target)) {
                throw new IllegalArgumentException("A file named \"" + filename + "\" already exists in this destination");
            }
            Files.write(target, content);

            return new StoredFile(subDirectory + "/" + filename, null);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to store file", e);
        }
    }

    /** Sanitizes a user-supplied destination sub-folder segment for use inside a storage path:
     * strips anything but letters/digits/space/underscore/hyphen, strips leading dots/spaces (so it
     * can never start with "." / ".."), and caps length. Returns "" for a blank/absent input. */
    public String sanitizeSubfolderSegment(String desired) {
        if (desired == null || desired.isBlank()) {
            return "";
        }
        String sanitized = desired.trim().replaceAll("[^A-Za-z0-9 _-]", "_");
        sanitized = sanitized.replaceAll("^[. ]+", "");
        return sanitized.length() > 100 ? sanitized.substring(0, 100) : sanitized;
    }

    private String sanitizeFilename(String desired, String requiredExtension) {
        String base = desired == null ? "" : desired.trim();
        // Keep only characters safe on every common filesystem; collapse everything else to '_'.
        base = base.replaceAll("[^A-Za-z0-9 ._()-]", "_");
        // Strip leading dots/spaces so a sanitized name can never start with "." (hidden file / "..").
        base = base.replaceAll("^[. ]+", "");
        if (base.isBlank()) {
            base = "export";
        }
        if (base.length() > 150) {
            base = base.substring(0, 150);
        }
        String ext = requiredExtension.startsWith(".") ? requiredExtension : "." + requiredExtension;
        return base.toLowerCase(java.util.Locale.ROOT).endsWith(ext.toLowerCase(java.util.Locale.ROOT)) ? base : base + ext;
    }

    public byte[] read(String relativePath) {
        try {
            return Files.readAllBytes(baseDir.resolve(relativePath));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read file: " + relativePath, e);
        }
    }

    public void delete(String relativePath) {
        try {
            Files.deleteIfExists(baseDir.resolve(relativePath));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to delete file: " + relativePath, e);
        }
    }

    /** Deletes a stored file only if it really sits inside the storage folder (a path read from
     * the database is never trusted to stay inside it). Returns whether a file was removed. */
    public boolean deleteIfInsideStorage(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return false;
        }
        try {
            Path root = baseDir.toAbsolutePath().normalize();
            Path target = root.resolve(relativePath).normalize();
            if (!target.startsWith(root) || target.equals(root)) {
                return false;
            }
            boolean removed = Files.deleteIfExists(target);
            // Tidy up: remove the manuscript's folder once its last file is gone.
            Path parent = target.getParent();
            if (parent != null && !parent.equals(root) && parent.startsWith(root)) {
                try (var entries = Files.list(parent)) {
                    if (entries.findAny().isEmpty()) {
                        Files.deleteIfExists(parent);
                    }
                }
            }
            return removed;
        } catch (IOException e) {
            return false;
        }
    }

    private String extensionOf(String originalFilename) {
        if (originalFilename == null) {
            return "";
        }
        int dot = originalFilename.lastIndexOf('.');
        return dot >= 0 ? originalFilename.substring(dot) : "";
    }

    public record StoredFile(String relativePath, String contentType) {
    }
}
