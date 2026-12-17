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
    void exactBranchShaAndRootTurnTheFeatureOn() {
        var decision = EquipmentProvenance.evaluate(
                metadata(true, EquipmentProvenance.BRANCH_REF, SHA),
                git(EquipmentProvenance.BRANCH_REF, SHA, root, root, true));

        assertThat(decision.enabled()).isTrue();
        assertThat(decision.sha()).isEqualTo(SHA);
        assertThat(decision.reason()).isEqualTo("OK");
    }

    @Test
    void anyMetadataMismatchIsOff() {
        assertThat(EquipmentProvenance.evaluate(
                metadata(false, EquipmentProvenance.BRANCH_REF, SHA),
                git(EquipmentProvenance.BRANCH_REF, SHA, root, root, true)).reason())
                .isEqualTo("METADATA_OFF");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, "refs/heads/main", SHA),
                git(EquipmentProvenance.BRANCH_REF, SHA, root, root, true)).reason())
                .isEqualTo("METADATA_BRANCH_MISMATCH");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, EquipmentProvenance.BRANCH_REF, "not-a-sha"),
                git(EquipmentProvenance.BRANCH_REF, SHA, root, root, true)).reason())
                .isEqualTo("METADATA_SHA_INVALID");
    }

    @Test
    void similarBranchTagDetachedAndMissingGitAreOff() {
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, EquipmentProvenance.BRANCH_REF, SHA),
                git("refs/heads/feature-equipment-checks-extra", SHA, root, root, true)).reason())
                .isEqualTo("LIVE_BRANCH_MISMATCH");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, EquipmentProvenance.BRANCH_REF, SHA),
                git(null, SHA, root, root, true)).reason())
                .isEqualTo("LIVE_BRANCH_MISMATCH");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, EquipmentProvenance.BRANCH_REF, SHA), null).reason())
                .isEqualTo("GIT_UNAVAILABLE");
    }

    @Test
    void shaMismatchAndRootMismatchAreOff() {
        String otherSha = "fedcba9876543210fedcba9876543210fedcba98";
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, EquipmentProvenance.BRANCH_REF, SHA),
                git(EquipmentProvenance.BRANCH_REF, otherSha, root, root, true)).reason())
                .isEqualTo("LIVE_SHA_MISMATCH");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, EquipmentProvenance.BRANCH_REF, SHA),
                git(EquipmentProvenance.BRANCH_REF, SHA, root, null, true)).reason())
                .isEqualTo("ROOT_MISMATCH");
        assertThat(EquipmentProvenance.evaluate(
                metadata(true, EquipmentProvenance.BRANCH_REF, SHA),
                git(EquipmentProvenance.BRANCH_REF, SHA, root, root, false)).reason())
                .isEqualTo("ROOT_MISMATCH");
    }
}