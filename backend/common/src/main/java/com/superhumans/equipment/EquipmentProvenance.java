package com.superhumans.equipment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * Build/build-run provenance for the equipment module.
 *
 * <p>The feature is intentionally available only in the exact local branch
 * {@code refs/heads/feature-equipment-checks}. The decision is made from two
 * independent facts:
 * <ul>
 *   <li>the Maven-generated {@code equipment-provenance.properties} resource
 *       (branch, SHA, root, enabled) — regenerated on every build and never
 *       committed;</li>
 *   <li>the live git state of the working tree at startup — the same exact
 *       branch, the same HEAD SHA, the same repository root.</li>
 * </ul>
 *
 * <p>Any failure, missing metadata, detached HEAD, tag, similar branch name,
 * different SHA or a run outside git is OFF. No environment variable, URL
 * parameter, browser storage or directory name can turn the feature on.
 */
public final class EquipmentProvenance {

    /** Exact symbolic ref of the only branch allowed to run the feature. */
    public static final String BRANCH_REF = "refs/heads/feature-equipment-checks";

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

    /** Returns the process-wide decision; evaluated once from metadata + git. */
    public static Decision current() {
        Decision value = cached;
        if (value == null) {
            synchronized (EquipmentProvenance.class) {
                value = cached;
                if (value == null) {
                    value = evaluate(readMetadata(), probeGit());
                    cached = value;
                }
            }
        }
        return value;
    }

    /** Test seam: evaluate an explicit metadata/git pair. */
    public static Decision evaluate(Metadata metadata, GitState git) {
        if (metadata == null || !metadata.enabled()) {
            return off("METADATA_OFF");
        }
        String buildBranch = strip(metadata.branch());
        String buildSha = strip(metadata.sha());
        if (!BRANCH_REF.equals(buildBranch)) {
            return off("METADATA_BRANCH_MISMATCH");
        }
        if (!validSha(buildSha)) {
            return off("METADATA_SHA_INVALID");
        }
        if (git == null) {
            return off("GIT_UNAVAILABLE");
        }
        if (!BRANCH_REF.equals(strip(git.symbolicRef()))) {
            return off("LIVE_BRANCH_MISMATCH");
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
        return new Decision(true, BRANCH_REF, buildSha.toLowerCase(), "OK");
    }

    private static Decision off(String reason) {
        return new Decision(false, BRANCH_REF, "", reason);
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