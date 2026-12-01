package com.doctrace.api.issue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.audit.AuditEventType;
import com.doctrace.core.distribution.DistributionState;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.model.DocumentVersion;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Delivery states: EMITTED before the first byte, SERVER_COMPLETED after the last, UNDETERMINED otherwise. */
class IssuedCopyTest {

    @TempDir
    Path keysDir;

    private IssueFixture f;
    private DocumentVersion doc;

    @BeforeEach
    void setUp() {
        f = new IssueFixture(keysDir);
        doc = f.publish(IssueFixture.pdf(1));
        f.grant(doc, IssueFixture.READER);
    }

    private IssuedCopy issue() {
        return f.service().issue(IssueFixture.READER, doc.documentId());
    }

    @Test
    void emittedIsRecordedBeforeTheFirstByte() throws IOException {
        IssuedCopy copy = issue();
        DistributionState[] seenAtFirstWrite = new DistributionState[1];
        OutputStream probe = new OutputStream() {
            @Override
            public void write(int b) {
                write(new byte[] {(byte) b}, 0, 1);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                if (seenAtFirstWrite[0] == null) {
                    seenAtFirstWrite[0] = f.registry.stateOf(copy.distributionId());
                }
            }
        };

        copy.writeTo(probe);

        assertEquals(DistributionState.EMITTED, seenAtFirstWrite[0]);
        assertEquals(DistributionState.SERVER_COMPLETED, f.registry.stateOf(copy.distributionId()));
    }

    @Test
    void anInterruptedTransferIsUndetermined() {
        IssuedCopy copy = issue();
        OutputStream broken = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("connection reset");
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw new IOException("connection reset");
            }
        };

        assertThrows(IOException.class, () -> copy.writeTo(broken));

        assertEquals(DistributionState.UNDETERMINED, f.registry.stateOf(copy.distributionId()));
        assertTrue(f.audit.readAll().stream().anyMatch(e -> e.type() == AuditEventType.PROCESSING_FAILURE
                && "TRANSFER_INTERRUPTED".equals(e.detail())));
    }

    @Test
    void ifEmittedCannotBeRecordedNothingIsWritten() {
        IssuedCopy copy = issue();
        f.registry.failUpdatesTo.add(DistributionState.EMITTED);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        IssueFailedException e = assertThrows(IssueFailedException.class, () -> copy.writeTo(out));

        assertEquals(FailureReason.RECORD_PERSISTENCE_FAILED, e.reason());
        assertEquals(0, out.size());
        assertEquals(DistributionState.UNDETERMINED, f.registry.stateOf(copy.distributionId()));
    }

    @Test
    void ifCompletionCannotBeRecordedTheOutcomeIsUndetermined() throws IOException {
        IssuedCopy copy = issue();
        f.registry.failUpdatesTo.add(DistributionState.SERVER_COMPLETED);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        copy.writeTo(out);

        assertEquals(copy.size(), out.size());
        assertEquals(DistributionState.UNDETERMINED, f.registry.stateOf(copy.distributionId()));
    }

    @Test
    void aCopyCanBeSentOnlyOnce() throws IOException {
        IssuedCopy copy = issue();
        copy.writeTo(new ByteArrayOutputStream());

        assertThrows(IllegalStateException.class, () -> copy.writeTo(new ByteArrayOutputStream()));
    }

    @Test
    void anAbandonedCopyIsUndeterminedAndCannotBeSentAfterwards() {
        IssuedCopy copy = issue();

        copy.abandon();

        assertEquals(DistributionState.UNDETERMINED, f.registry.stateOf(copy.distributionId()));
        assertThrows(IllegalStateException.class, () -> copy.writeTo(new ByteArrayOutputStream()));
    }
}
