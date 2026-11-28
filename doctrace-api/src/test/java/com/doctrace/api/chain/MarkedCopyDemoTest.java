package com.doctrace.api.chain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.doctrace.api.bootstrap.DocTraceConfig;
import com.doctrace.api.bootstrap.DocTraceServices;
import com.doctrace.api.issue.IssueFailedException;
import com.doctrace.api.issue.IssuedCopy;
import com.doctrace.api.publish.FileRejectedException;
import com.doctrace.api.publish.PublicationService;
import com.doctrace.api.resource.RestHarness;
import com.doctrace.api.verify.DistributionMatch;
import com.doctrace.api.verify.VerificationResult;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.AccessGrant;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.Role;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Opt-in demo on your own PDF. Does nothing (reported as skipped) unless both properties are set:
 *
 * <pre>
 * mvn -B -ntp clean verify -Ddoctrace.demo.pdf=C:\path\to\file.pdf -Ddoctrace.demo.out=C:\some\folder
 * </pre>
 *
 * It publishes the PDF, issues one marked copy to a demo reader, writes the copy into the
 * output folder, then verifies that copy and prints the verdict. Keys are throwaway keys
 * made for this run only, so the copy can be verified only within the same run.
 * The output folder must exist and must not be inside a git working tree (for example
 * this project); an existing file is never overwritten.
 */
class MarkedCopyDemoTest {

    static final String PDF_PROPERTY = "doctrace.demo.pdf";
    static final String OUT_PROPERTY = "doctrace.demo.out";

    private static final UserId PUBLISHER = new UserId("demo-publisher");
    private static final UserId READER = new UserId("demo-reader");
    private static final UserId AUDITOR = new UserId("demo-auditor");

    @TempDir
    Path keysDir;

    @Test
    void issuesAndVerifiesAMarkedCopyOfYourPdf() throws IOException {
        String pdfSetting = System.getProperty(PDF_PROPERTY);
        String outSetting = System.getProperty(OUT_PROPERTY);
        Assumptions.assumeTrue(pdfSetting != null && !pdfSetting.isBlank()
                && outSetting != null && !outSetting.isBlank(),
                "demo not requested: pass -D" + PDF_PROPERTY + "=<pdf> and -D" + OUT_PROPERTY + "=<folder>");

        Path pdf = Path.of(pdfSetting).toAbsolutePath().normalize();
        Path out = Path.of(outSetting).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(pdf), PDF_PROPERTY + " must be an existing file: " + pdf);
        assertTrue(Files.isDirectory(out), OUT_PROPERTY + " must be an existing folder: " + out);
        assertFalse(insideGitWorkingTree(out),
                OUT_PROPERTY + " must be outside the project (and any git working tree): " + out);

        Map<String, String> props = RestHarness.keystoreProperties(keysDir);
        props.put(DocTraceConfig.ALLOW_UNSCANNED_UPLOADS, "true"); // no antivirus is connected yet
        try (DocTraceServices services = DocTraceServices.build(DocTraceConfig.from(props::get),
                Clock.systemUTC(), Executors.defaultThreadFactory())) {
            for (UserId user : new UserId[] {PUBLISHER, READER, AUDITOR}) {
                Role role = user == PUBLISHER ? Role.PUBLISHER : user == READER ? Role.READER : Role.AUDITOR;
                services.accounts().save(new Account(user, EnumSet.of(role), new ConfidentialityLevel(1), true));
            }

            PublicationService.Published published;
            try {
                published = services.publication().publish(PUBLISHER, Files.readAllBytes(pdf), 1);
            } catch (FileRejectedException e) {
                fail("DocTrace refuses this PDF: " + e.reasonCode());
                return;
            }
            services.grants().add(AccessGrant.of(published.version().documentId(), READER,
                    Instant.now().minusSeconds(60), null));

            IssuedCopy issued;
            try {
                issued = services.issue().issue(READER, published.version().documentId());
            } catch (IssueFailedException e) {
                fail("DocTrace could not issue a copy: " + e.reason());
                return;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            issued.writeTo(bytes);
            byte[] copy = bytes.toByteArray();

            Path written = out.resolve("doctrace-" + issued.distributionId().toString().substring(0, 8) + ".pdf");
            Files.write(written, copy, StandardOpenOption.CREATE_NEW);

            VerificationResult result = services.verification().verify(AUDITOR, copy);

            System.out.println();
            System.out.println("=== DocTrace demo ===");
            System.out.println("Input           : " + pdf + " (" + published.pages() + " pages)");
            System.out.println("Marked copy     : " + written);
            System.out.println("Distribution id : " + issued.distributionId());
            System.out.println("Copy SHA-256    : " + issued.sha256());
            System.out.println("Verdict         : " + result.verdict());
            for (DistributionMatch m : result.matches()) {
                System.out.println("  match         : distribution " + m.distributionId() + ", evidence "
                        + m.evidence() + ", state " + m.state());
            }
            System.out.println("Alerts          : " + (result.alerts().isEmpty() ? "none" : result.alerts()));
            System.out.println("Note            : " + result.notice());
            System.out.println("Keys were throwaway keys for this run: the copy cannot be verified later.");
            System.out.println();

            assertEquals(issued.distributionId(), result.matches().getFirst().distributionId());
        }
    }

    private static boolean insideGitWorkingTree(Path folder) {
        for (Path dir = folder; dir != null; dir = dir.getParent()) {
            if (Files.exists(dir.resolve(".git"), LinkOption.NOFOLLOW_LINKS)) {
                return true;
            }
        }
        return false;
    }
}
