package com.example.imageserver.processing;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Finds and runs command line tools (cwebp, avifenc, heif-dec, sips, ...).
 * Commands are started directly (no shell), so file names can never be interpreted as shell syntax;
 * all file names are server-chosen temporary files anyway.
 */
final class ExternalTools {

    private static final int MAX_OUTPUT_IN_ERROR = 500;

    private ExternalTools() {
    }

    static boolean isMacOs() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** Looks for an executable on the PATH and in the extra directories. */
    static Optional<Path> find(String name, List<Path> extraDirs) {
        Set<Path> dirs = new LinkedHashSet<>();
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(File.pathSeparator)) {
                if (!dir.isBlank()) dirs.add(Path.of(dir));
            }
        }
        dirs.addAll(extraDirs);
        List<String> names = isWindows() ? List.of(name + ".exe", name) : List.of(name);
        for (Path dir : dirs) {
            for (String n : names) {
                Path candidate = dir.resolve(n);
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                    return Optional.of(candidate);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Runs a command and waits for it; throws if it does not finish in time or exits with an
     * error. Returns the combined stdout/stderr.
     */
    static String run(List<String> command, Path workDir, Duration timeout) throws IOException {
        Path output = Files.createTempFile(workDir, "out-", ".log");
        ProcessBuilder pb = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .redirectInput(ProcessBuilder.Redirect.from(nullFile()));
        Process process = pb.start();
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IOException(command.getFirst() + " did not finish within " + timeout.toSeconds() + "s");
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for " + command.getFirst(), e);
        }
        String text = Files.readString(output, StandardCharsets.UTF_8);
        if (process.exitValue() != 0) {
            String tail = text.length() > MAX_OUTPUT_IN_ERROR ? text.substring(text.length() - MAX_OUTPUT_IN_ERROR) : text;
            throw new IOException(command.getFirst() + " failed with exit code " + process.exitValue() + ": " + tail.strip());
        }
        return text;
    }

    private static File nullFile() {
        return new File(isWindows() ? "NUL" : "/dev/null");
    }

    static void deleteRecursively(Path dir) {
        if (dir == null) return;
        try (Stream<Path> paths = Files.walk(dir)) {
            List<Path> all = new ArrayList<>(paths.toList());
            all.sort(Comparator.reverseOrder());
            for (Path p : all) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
            // temporary files; the OS cleans them up eventually
        }
    }
}
