package com.superhumans.llp.transfer;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/** Protected evidence file. Values, patient data and hashes never enter it. */
final class Evidence implements AutoCloseable {
    private final Path path;
    private BufferedWriter writer;

    private Evidence(Path path) {
        this.path = path;
    }

    static Evidence create(Path directory, UUID runId) {
        try {
            Path root = directory == null
                    ? Path.of(System.getProperty("java.io.tmpdir"))
                    : directory;
            Files.createDirectories(root);
            Path file = root.resolve("llp-verify-" + runId + "-" + Instant.now().toEpochMilli() + ".txt");
            Files.deleteIfExists(file);
            Files.createFile(file);
            restrict(file);
            return new Evidence(file);
        } catch (IOException failure) {
            throw new TransferException("EVIDENCE_UNAVAILABLE", failure);
        }
    }

    private static void restrict(Path file) {
        try {
            Set<PosixFilePermission> permissions = EnumSet.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(file, permissions);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows and non-POSIX file systems use their own ACLs.
        }
    }

    void write(String line) {
        try {
            if (writer == null) {
                writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                        StandardOpenOption.APPEND);
            }
            writer.write(line);
            writer.newLine();
        } catch (IOException failure) {
            throw new TransferException("EVIDENCE_WRITE_FAILED", failure);
        }
    }

    Path path() {
        return path;
    }

    boolean isEmpty() {
        try {
            return !Files.exists(path) || Files.size(path) == 0;
        } catch (IOException failure) {
            return false;
        }
    }

    @Override
    public void close() {
        if (writer == null) {
            return;
        }
        try {
            writer.close();
        } catch (IOException ignored) {
            // The caller already has the result; a close failure does not change it.
        }
    }
}
