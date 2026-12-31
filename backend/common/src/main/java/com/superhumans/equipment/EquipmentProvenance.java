package com.superhumans.equipment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/** Verify the common revision against the packaged application or the live development checkout. */
public final class EquipmentProvenance {

    private static final String METADATA_RESOURCE = "/equipment-provenance.properties";

    private static volatile Decision cached;

    private EquipmentProvenance() {
    }

    /** Build metadata read from the generated classpath resource. */
    public record Metadata(boolean enabled, String branch, String sha, String root) {
    }

    /** Live git state of the working tree. */
    public record GitState(String symbolicRef, String headSha, Path repoRoot, Path expectedRoot,
                           boolean sentinels) {
    }

    /** The single decision used by Spring, Liquibase, permissions and queries. */
    public record Decision(boolean enabled, String branch, String sha, String reason) {
    }

    /** Returns the process-wide decision; evaluated once at startup. */
    public static Decision current() {
        Decision value = cached;
        if (value == null) {
            synchronized (EquipmentProvenance.class) {
                value = cached;
                if (value == null) {
                    Metadata metadata = readMetadata();
                    var location = EquipmentProvenance.class.getResource("EquipmentProvenance.class");
                    value = location != null && "jar".equals(location.getProtocol())
                            && location.getPath().contains("!BOOT-INF/lib/")
                            ? evaluatePackage(metadata, assemblySha())
                            : evaluate(metadata, probeGit());
                    cached = value;
                }
            }
        }
        return value;
    }

    // A deployed Boot JAR may run on a different host with no checkout or Git executable.
    private static String assemblySha() {
        try (InputStream stream = EquipmentProvenance.class.getResourceAsStream("/equipment-assembly.sha")) {
            return stream == null ? null : new String(stream.readAllBytes(), StandardCharsets.US_ASCII).strip();
        } catch (IOException failure) {
            return null;
        }
    }

    static Decision evaluatePackage(Metadata metadata, String revision) {
        if (metadata == null || !metadata.enabled()) {
            return off("METADATA_OFF");
        }
        String sha = strip(metadata.sha());
        if (!validSha(sha)) {
            return off("METADATA_SHA_INVALID");
        }
        if (!validSha(revision)) {
            return off("ASSEMBLY_SHA_INVALID");
        }
        if (!sha.equalsIgnoreCase(revision)) {
            return off("ASSEMBLY_SHA_MISMATCH");
        }
        return new Decision(true, metadata.branch(), sha.toLowerCase(), "OK_PACKAGED");
    }

    /** Test seam: evaluate an explicit metadata/git pair. */
    public static Decision evaluate(Metadata metadata, GitState git) {
        if (metadata == null || !metadata.enabled()) {
            return off("METADATA_OFF");
        }
        String buildSha = strip(metadata.sha());
        if (!validSha(buildSha)) {
            return off("METADATA_SHA_INVALID");
        }
        if (git == null) {
            return off("GIT_UNAVAILABLE");
        }
        if (!buildSha.equalsIgnoreCase(strip(git.headSha()))) {
            return off("LIVE_SHA_MISMATCH");
        }
        Path buildRoot = pathOf(metadata.root());
        if (!samePath(buildRoot, git.expectedRoot())
                || !samePath(git.repoRoot(), git.expectedRoot())
                || !git.sentinels()) {
            return off("ROOT_MISMATCH");
        }
        return new Decision(true, git.symbolicRef(), buildSha.toLowerCase(), "OK");
    }

    private static Decision off(String reason) {
        return new Decision(false, "", "", reason);
    }

    private static boolean validSha(String value) {
        return value != null && value.matches("[0-9a-fA-F]{40}");
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }

    private static Path pathOf(String value) {
        String path = strip(value);
        if (path == null || path.isBlank()) {
            return null;
        }
        try {
            return Path.of(path).toAbsolutePath();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static boolean samePath(Path repoRoot, Path expectedRoot) {
        if (repoRoot == null || expectedRoot == null) {
            return false;
        }
        try {
            return Files.isSameFile(repoRoot, expectedRoot);
        } catch (IOException ignored) {
            return repoRoot.toAbsolutePath().normalize()
                    .equals(expectedRoot.toAbsolutePath().normalize());
        }
    }

    static Metadata readMetadata() {
        Properties properties = new Properties();
        try (InputStream stream = EquipmentProvenance.class.getResourceAsStream(METADATA_RESOURCE)) {
            if (stream == null) {
                return new Metadata(false, null, null, null);
            }
            properties.load(stream);
        } catch (IOException failure) {
            return new Metadata(false, null, null, null);
        }
        return new Metadata(
                Boolean.parseBoolean(strip(properties.getProperty("equipment.provenance.enabled"))),
                properties.getProperty("equipment.provenance.branch"),
                properties.getProperty("equipment.provenance.sha"),
                properties.getProperty("equipment.provenance.root"));
    }

    static GitState probeGit() {
        Path expected = findRepoRoot(Path.of(System.getProperty("user.dir", ".")).toAbsolutePath());
        if (expected == null) {
            return new GitState(null, null, null, null, false);
        }
        String branch = git(expected, "symbolic-ref", "--quiet", "HEAD");
        String sha = git(expected, "rev-parse", "HEAD");
        String root = git(expected, "rev-parse", "--show-toplevel");
        boolean sentinels = Files.exists(expected.resolve("backend/pom.xml"))
                && Files.exists(expected.resolve("frontend/package.json"))
                && Files.exists(expected.resolve("AGENTS.md"))
                && Files.exists(expected.resolve(".git"));
        Path repoRoot = null;
        if (root != null && !root.isBlank()) {
            try {
                repoRoot = Path.of(root.strip()).toAbsolutePath();
            } catch (RuntimeException ignored) {
                repoRoot = null;
            }
        }
        return new GitState(branch, sha, repoRoot, expected, sentinels);
    }

    private static Path findRepoRoot(Path start) {
        Path current = start;
        while (current != null) {
            if (Files.exists(current.resolve(".git"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static String git(Path root, String... args) {
        String[] command = new String[args.length + 3];
        command[0] = "git";
        command[1] = "-C";
        command[2] = root.toString();
        System.arraycopy(args, 0, command, 3, args.length);
        try {
            Process process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            if (process.exitValue() != 0) {
                return null;
            }
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException | InterruptedException failure) {
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return null;
        }
    }
}