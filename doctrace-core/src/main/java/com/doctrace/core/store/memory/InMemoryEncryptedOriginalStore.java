package com.doctrace.core.store.memory;

import com.doctrace.core.error.ConflictException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.VersionId;
import com.doctrace.core.store.EncryptedOriginalStore;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe, in-memory {@link EncryptedOriginalStore}. Bytes are copied on the way in
 * and out. Lost on restart; used until encrypted file storage is added.
 */
public final class InMemoryEncryptedOriginalStore implements EncryptedOriginalStore {

    private final ConcurrentMap<VersionId, byte[]> blobs = new ConcurrentHashMap<>();

    @Override
    public void put(VersionId versionId, byte[] ciphertext) {
        if (versionId == null) {
            throw new InvalidInputException("versionId is required");
        }
        if (ciphertext == null || ciphertext.length == 0) {
            throw new InvalidInputException("ciphertext is required");
        }
        if (blobs.putIfAbsent(versionId, ciphertext.clone()) != null) {
            throw new ConflictException("Version already has stored bytes");
        }
    }

    @Override
    public Optional<byte[]> get(VersionId versionId) {
        if (versionId == null) {
            return Optional.empty();
        }
        byte[] stored = blobs.get(versionId);
        return stored == null ? Optional.empty() : Optional.of(stored.clone());
    }
}
