package com.superhumans.equipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EquipmentProvenanceTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    @TempDir
    Path root;

    private EquipmentProvenance.Metadata metadata(boolean enabled, String branch, String sha) {
        return new EquipmentProvenance.Metadata(enabled, branch, sha, root.toString());
    }

    private EquipmentProvenance.GitState git(String branch, String sha, Path repoRoot,
                                             Path expectedRoot, boolean sentinels) {
        return new EquipmentProvenance.GitState(branch, sha, repoRoot, expectedRoot, sentinels);
    }

    @Test
    void matchingShaAndRootTurnTheFeatureOn() {
        var decision = EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", SHA),
                git("refs/heads/main", SHA, root, root, true));

        assertThat(decision.enabled()).isTrue();
        assertThat(decision.sha()).isEqualTo(SHA);
        assertThat(decision.reason()).isEqualTo("OK");
    }

    @Test
    void anyMetadataMismatchIsOff() {
        assertThat(EquipmentProvenance.evaluate(
                metadata(false, "refs/heads/main", SHA),
                git("refs/heads/main", SHA, root, root, true)).reason())
                .isEqualTo("METADATA_OFF");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", "not-a-sha"),
                git("refs/heads/main", SHA, root, root, true)).reason())
                .isEqualTo("METADATA_SHA_INVALID");
    }

    @Test
    void branchNamesAndDetachedHeadAreAllowedButGitIsRequired() {
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", SHA),
                git("refs/heads/release", SHA, root, root, true)).reason())
                .isEqualTo("OK");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", SHA),
                git(null, SHA, root, root, true)).reason())
                .isEqualTo("OK");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", SHA), null).reason())
                .isEqualTo("GIT_UNAVAILABLE");
    }

    @Test
    void shaMismatchAndRootMismatchAreOff() {
        String otherSha = "fedcba9876543210fedcba9876543210fedcba98";
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", SHA),
                git("refs/heads/main", otherSha, root, root, true)).reason())
                .isEqualTo("LIVE_SHA_MISMATCH");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", SHA),
                git("refs/heads/main", SHA, root, null, true)).reason())
                .isEqualTo("ROOT_MISMATCH");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", SHA),
                git("refs/heads/main", SHA, root, root, false)).reason())
                .isEqualTo("ROOT_MISMATCH");
    }
}