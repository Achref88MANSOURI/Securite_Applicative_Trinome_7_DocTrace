package com.doctrace.security.proof;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.distribution.ProofTag;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.model.Sha256Digest;
import com.doctrace.security.TestKeys;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** SR-14 verification criteria: change any field, drop the tag or use another key, and the check fails. */
class DistributionProofsTest {

    private static final Instant T0 = Instant.parse("2026-11-28T10:00:00Z");
    private static final Sha256Digest SHA_A = sha(1);
    private static final Sha256Digest SHA_B = sha(2);

    @TempDir
    Path keysDir;

    private DistributionProofs proofs;

    @BeforeEach
    void setUp() {
        proofs = new DistributionProofs(TestKeys.keyService(keysDir));
    }

    private static Sha256Digest sha(int firstByte) {
        byte[] b = new byte[32];
        b[0] = (byte) firstByte;
        return new Sha256Digest(b);
    }

    /** A PREPARED record: every field has a value except failureReason. */
    private static DistributionRecord prepared() {
        return new DistributionRecord(
                DistributionId.parse("11111111-1111-4111-8111-111111111111"),
                DocumentId.parse("22222222-2222-4222-8222-222222222222"),
                VersionId.parse("33333333-3333-4333-8333-333333333333"),
                new UserId("reader-a"), T0, DistributionState.PREPARED, T0.plusSeconds(1), SHA_A, null);
    }

    /** A FAILED record, to have a failureReason to change. */
    private static DistributionRecord failed() {
        DistributionRecord p = prepared();
        return new DistributionRecord(p.distributionId(), p.documentId(), p.versionId(), p.recipient(),
                p.issuedAt(), DistributionState.FAILED, p.stateChangedAt(), p.finalSha256(),
                FailureReason.MARKING_FAILED);
    }

    static Stream<Arguments> singleFieldChanges() {
        Map<String, UnaryOperator<DistributionRecord>> changes = Map.of(
                "distributionId", r -> new DistributionRecord(DistributionId.random(), r.documentId(), r.versionId(),
                        r.recipient(), r.issuedAt(), r.state(), r.stateChangedAt(), r.finalSha256(), r.failureReason()),
                "documentId", r -> new DistributionRecord(r.distributionId(), DocumentId.random(), r.versionId(),
                        r.recipient(), r.issuedAt(), r.state(), r.stateChangedAt(), r.finalSha256(), r.failureReason()),
                "versionId", r -> new DistributionRecord(r.distributionId(), r.documentId(), VersionId.random(),
                        r.recipient(), r.issuedAt(), r.state(), r.stateChangedAt(), r.finalSha256(), r.failureReason()),
                "recipient", r -> new DistributionRecord(r.distributionId(), r.documentId(), r.versionId(),
                        new UserId("reader-b"), r.issuedAt(), r.state(), r.stateChangedAt(), r.finalSha256(), r.failureReason()),
                "issuedAt", r -> new DistributionRecord(r.distributionId(), r.documentId(), r.versionId(),
                        r.recipient(), r.issuedAt().minusMillis(1), r.state(), r.stateChangedAt(), r.finalSha256(), r.failureReason()),
                "state", r -> new DistributionRecord(r.distributionId(), r.documentId(), r.versionId(),
                        r.recipient(), r.issuedAt(), DistributionState.EMITTED, r.stateChangedAt(), r.finalSha256(), null),
                "stateChangedAt", r -> new DistributionRecord(r.distributionId(), r.documentId(), r.versionId(),
                        r.recipient(), r.issuedAt(), r.state(), r.stateChangedAt().plusMillis(1), r.finalSha256(), r.failureReason()),
                "finalSha256", r -> new DistributionRecord(r.distributionId(), r.documentId(), r.versionId(),
                        r.recipient(), r.issuedAt(), r.state(), r.stateChangedAt(), SHA_B, r.failureReason()));
        return changes.entrySet().stream().map(e -> Arguments.of(e.getKey(), e.getValue()));
    }

    @Test
    void anUnchangedRecordWithItsTagIsValid() {
        assertEquals(ProofCheck.VALID, proofs.check(proofs.sign(prepared())));
        assertEquals(ProofCheck.VALID, proofs.check(proofs.sign(failed())));
    }

    @ParameterizedTest(name = "changing {0} invalidates the tag")
    @MethodSource("singleFieldChanges")
    void changingAnyFieldInvalidatesTheTag(String field, UnaryOperator<DistributionRecord> change) {
        AuthenticatedDistribution signed = proofs.sign(prepared());
        DistributionRecord altered = change.apply(signed.record());

        assertNotEquals(signed.record(), altered);
        assertEquals(ProofCheck.INVALID, proofs.check(new AuthenticatedDistribution(altered, signed.tag())));
    }

    @Test
    void changingTheFailureReasonInvalidatesTheTag() {
        AuthenticatedDistribution signed = proofs.sign(failed());
        DistributionRecord r = signed.record();
        DistributionRecord altered = new DistributionRecord(r.distributionId(), r.documentId(), r.versionId(),
                r.recipient(), r.issuedAt(), r.state(), r.stateChangedAt(), r.finalSha256(),
                FailureReason.ACCESS_REVOKED_BEFORE_DELIVERY);

        assertEquals(ProofCheck.INVALID, proofs.check(new AuthenticatedDistribution(altered, signed.tag())));
    }

    @Test
    void aBlankedTagOrATagFromAnotherRecordIsInvalid() {
        AuthenticatedDistribution signed = proofs.sign(prepared());
        AuthenticatedDistribution other = proofs.sign(failed());

        assertEquals(ProofCheck.INVALID, proofs.check(new AuthenticatedDistribution(signed.record(),
                new ProofTag(signed.tag().keyId(), new byte[32]))));
        assertEquals(ProofCheck.INVALID, proofs.check(new AuthenticatedDistribution(signed.record(), other.tag())));
    }

    @Test
    void aTagMadeWithAnotherKeyIsInvalid(@TempDir Path otherDir) {
        // Same key id, different key bytes.
        DistributionProofs otherProofs = new DistributionProofs(TestKeys.keyService(otherDir));

        assertEquals(ProofCheck.INVALID, proofs.check(otherProofs.sign(prepared())));
    }

    @Test
    void aTagNamingAnUnknownKeyIsReportedAsSuch() {
        AuthenticatedDistribution signed = proofs.sign(prepared());
        ProofTag relabelled = new ProofTag("retired-key", signed.tag().mac());

        assertEquals(ProofCheck.UNKNOWN_KEY, proofs.check(new AuthenticatedDistribution(signed.record(), relabelled)));
    }

    @Test
    void nothingToCheckIsInvalid() {
        assertEquals(ProofCheck.INVALID, proofs.check(null));
    }

    @Test
    void tagsUseTheCurrentHmacKeyId() {
        assertEquals(TestKeys.MAC_ALIAS, proofs.sign(prepared()).tag().keyId());
    }
}
