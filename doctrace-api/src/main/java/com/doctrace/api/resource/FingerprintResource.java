package com.doctrace.api.resource;

import com.doctrace.api.bootstrap.DocTraceServices;
import com.doctrace.api.capacity.Operation;
import com.doctrace.api.verify.DistributionMatch;
import com.doctrace.api.verify.IntegrityAlert;
import com.doctrace.api.verify.VerificationResult;
import com.doctrace.api.verify.VerificationService;
import com.doctrace.api.web.BoundedBody;
import com.doctrace.api.web.CallerIdentity;
import com.doctrace.api.web.JsonWriter;
import com.doctrace.core.id.UserId;
import com.doctrace.document.watermark.PdfWatermarker;
import com.doctrace.security.access.RoleNames;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/** POST /api/fingerprint/check: verification of a suspect file (spec 2.5, S3). AUDITOR only. */
@Path("/fingerprint")
@RequestScoped
public class FingerprintResource {

    @Inject
    DocTraceServices services;

    /** For CDI. */
    public FingerprintResource() {
    }

    public FingerprintResource(DocTraceServices services) {
        this.services = services;
    }

    /** AUDITOR by token role; VerificationService checks the DocTrace account role again. */
    @POST
    @RolesAllowed(RoleNames.AUDITOR)
    @Path("/check")
    @Consumes({"application/pdf", MediaType.APPLICATION_OCTET_STREAM})
    @Produces(MediaType.APPLICATION_JSON)
    public Response check(@Context SecurityContext security,
            @HeaderParam(HttpHeaders.CONTENT_LENGTH) Long contentLength,
            InputStream body) {
        UserId caller = CallerIdentity.require(security);
        services.quota().acquire(caller, Operation.VERIFY);
        byte[] suspect = BoundedBody.read(body, contentLength, PdfWatermarker.MAX_MARKED_BYTES);
        VerificationService verification = services.verification();

        VerificationResult result = services.gate().run(() -> verification.verify(caller, suspect), late -> { });

        return Response.ok(JsonWriter.write(toJson(result)), MediaType.APPLICATION_JSON_TYPE).build();
    }

    /** Only identifiers, codes and counts: the result never names a person. */
    static Map<String, Object> toJson(VerificationResult r) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("verificationId", r.verificationId().toString());
        json.put("suspectSha256", r.suspectSha256().toHex());
        json.put("verdict", r.verdict());
        json.put("markReading", r.markReading());
        json.put("unmatchedMarks", r.unmatchedMarks());
        json.put("matches", r.matches().stream().map(FingerprintResource::match).toList());
        json.put("alerts", r.alerts().stream().map(FingerprintResource::alert).toList());
        json.put("notice", r.notice());
        return json;
    }

    private static Map<String, Object> match(DistributionMatch m) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("distributionId", m.distributionId().toString());
        json.put("documentId", m.documentId().toString());
        json.put("versionId", m.versionId().toString());
        json.put("state", m.state());
        json.put("evidence", m.evidence());
        json.put("pagesWithMark", m.pagesWithMark());
        return json;
    }

    private static Map<String, Object> alert(IntegrityAlert a) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("distributionId", a.distributionId().toString());
        json.put("kind", a.kind());
        return json;
    }
}
