package com.doctrace.security.proof;

import com.doctrace.core.distribution.AuthenticatedDistribution;
import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.distribution.ProofTag;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.security.keys.KeyPurpose;
import com.doctrace.security.keys.KeyService;
import com.doctrace.security.keys.KeyUnavailableException;
import java.security.MessageDigest;

/**
 * HMAC-SHA-256 proofs over distribution records (SR-14). The key is derived for this
 * purpose only and is separate from the document encryption key.
 */
public final class DistributionProofs {

    private final KeyService keys;

    public DistributionProofs(KeyService keys) {
        if (keys == null) {
            throw new InvalidInputException("keys are required");
        }
        this.keys = keys;
    }

    /** Tags the record with the current HMAC key. */
    public AuthenticatedDistribution sign(DistributionRecord record) {
        String keyId = keys.currentMacKeyId();
        byte[] mac = keys.mac(KeyPurpose.DISTRIBUTION_PROOF, keyId, CanonicalDistributionEncoding.encode(record));
        return new AuthenticatedDistribution(record, new ProofTag(keyId, mac));
    }

    /** Recomputes the tag and compares it in constant time. Never throws for a bad tag. */
    public ProofCheck check(AuthenticatedDistribution distribution) {
        if (distribution == null) {
            return ProofCheck.INVALID;
        }
        ProofTag tag = distribution.tag();
        byte[] expected;
        try {
            expected = keys.mac(KeyPurpose.DISTRIBUTION_PROOF, tag.keyId(),
                    CanonicalDistributionEncoding.encode(distribution.record()));
        } catch (KeyUnavailableException e) {
            return ProofCheck.UNKNOWN_KEY;
        }
        return MessageDigest.isEqual(expected, tag.mac()) ? ProofCheck.VALID : ProofCheck.INVALID;
    }
}
