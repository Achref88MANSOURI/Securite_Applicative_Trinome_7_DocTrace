package com.doctrace.core.store;

import com.doctrace.core.id.VersionId;
import java.util.Optional;

/**
 * Storage for the encrypted bytes of each original (SR-07). Callers only ever put
 * ciphertext here; the keys live elsewhere. Stored originals cannot be replaced.
 */
public interface EncryptedOriginalStore {

    /** Stores a copy of the bytes. Fails with a ConflictException if the version already has bytes. */
    void put(VersionId versionId, byte[] ciphertext);

    /** A copy of the stored bytes, so callers cannot change what is stored. */
    Optional<byte[]> get(VersionId versionId);
}
