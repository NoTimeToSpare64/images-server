package com.example.imageserver.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Stores files on the file system under a server-chosen key
 * (e.g. {@code <uuid>.jpg}, {@code <uuid>-thumb.jpg}), so user-supplied file names
 * never end up in a path. The metadata lives in the database.
 */
@Component
public class ImageStorage {

    private static final Logger log = LoggerFactory.getLogger(ImageStorage.class);
    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9-]+\\.[a-z0-9]+");

    private final Path root;

    public ImageStorage(StorageProperties properties) {
        this.root = properties.location().toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new StorageException("Could not create storage directory: " + root, e);
        }
        log.info("Images are stored in {}", root);
    }

    public void write(String key, byte[] data) {
        Path target = resolve(key);
        Path tmp = target.resolveSibling(key + ".tmp");
        try {
            Files.write(tmp, data);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            deleteQuietly(tmp);
            throw new StorageException("Could not save file: " + key, e);
        }
    }

    public byte[] read(String key) {
        try {
            return Files.readAllBytes(resolve(key));
        } catch (IOException e) {
            throw new StorageException("Could not read file: " + key, e);
        }
    }

    public boolean exists(String key) {
        return key != null && Files.isReadable(resolve(key));
    }

    public Resource load(String key) {
        Path path = resolve(key);
        if (!Files.isReadable(path)) {
            throw new StorageException("File not found: " + key, null);
        }
        return new PathResource(path);
    }

    /** The storage directory (absolute). */
    public Path root() {
        return root;
    }

    /** Number of stored files (originals and all versions). */
    public long countFiles() throws IOException {
        try (Stream<Path> files = Files.list(root)) {
            return files.filter(Files::isRegularFile).count();
        }
    }

    /** Deletes files; errors are logged but not thrown. {@code null} keys are ignored. */
    public void deleteQuietly(String... keys) {
        for (String key : keys) {
            if (key != null) {
                deleteQuietly(resolve(key));
            }
        }
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("Could not delete file {}", path, e);
        }
    }

    private Path resolve(String key) {
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new StorageException("Invalid storage key: " + key, null);
        }
        Path path = root.resolve(key).normalize();
        if (!root.equals(path.getParent())) {
            throw new StorageException("Invalid storage key: " + key, null);
        }
        return path;
    }
}
