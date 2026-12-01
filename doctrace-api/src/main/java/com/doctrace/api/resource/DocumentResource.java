package com.doctrace.api.resource;

import com.doctrace.api.bootstrap.DocTraceServices;
import com.doctrace.api.capacity.Operation;
import com.doctrace.api.issue.DocumentUnavailableException;
import com.doctrace.api.issue.IssueService;
import com.doctrace.api.issue.IssuedCopy;
import com.doctrace.api.publish.PublicationService;
import com.doctrace.api.web.BoundedBody;
import com.doctrace.api.web.CallerIdentity;
import com.doctrace.api.web.JsonWriter;
import com.doctrace.core.DocTraceLimits;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.id.UserId;
import com.doctrace.security.access.RoleNames;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Publication and download of documents (spec 2.5). Each request: identity from the
 * security context, then the per-user quota, then the bounded body, then the job gate.
 */
@Path("/documents")
@RequestScoped
public class DocumentResource {

    private static final String PDF = "application/pdf";

    @Inject
    DocTraceServices services;

    /** For CDI. */
    public DocumentResource() {
    }

    public DocumentResource(DocTraceServices services) {
        this.services = services;
    }

    /**
     * POST /api/documents?classification=N with the PDF as body. PUBLISHER only: the token role
     * is checked here, and PublicationService checks the DocTrace account role again.
     */
    @POST
    @RolesAllowed(RoleNames.PUBLISHER)
    @Consumes(PDF)
    @Produces(MediaType.APPLICATION_JSON)
    public Response publish(@Context SecurityContext security,
            @QueryParam("classification") Integer classification,
            @HeaderParam(HttpHeaders.CONTENT_LENGTH) Long contentLength,
            InputStream body) {
        UserId caller = CallerIdentity.require(security);
        services.quota().acquire(caller, Operation.PUBLISH);
        if (classification == null) {
            throw new InvalidInputException("classification is required");
        }
        byte[] pdf = BoundedBody.read(body, contentLength, DocTraceLimits.MAX_DOCUMENT_BYTES);
        PublicationService publication = services.publication();
        int rank = classification;

        PublicationService.Published published = services.gate()
                .run(() -> publication.publish(caller, pdf, rank), late -> { });

        Map<String, Object> json = new LinkedHashMap<>();
        json.put("documentId", published.version().documentId().toString());
        json.put("versionId", published.version().versionId().toString());
        json.put("sha256", published.version().originalSha256().toHex());
        json.put("pages", published.pages());
        json.put("classification", published.version().classification().rank());
        return Response.status(Response.Status.CREATED).type(MediaType.APPLICATION_JSON_TYPE)
                .entity(JsonWriter.write(json)).build();
    }

    /**
     * GET /api/documents/{id}/download: a marked copy for the caller. READER or PUBLISHER by
     * token role; IssueService still requires the account role, an active grant and clearance.
     */
    @GET
    @RolesAllowed({RoleNames.READER, RoleNames.PUBLISHER})
    @Path("/{id}/download")
    @Produces(PDF)
    public Response download(@Context SecurityContext security, @PathParam("id") String id) {
        UserId caller = CallerIdentity.require(security);
        services.quota().acquire(caller, Operation.DOWNLOAD);
        DocumentId documentId;
        try {
            documentId = DocumentId.parse(id);
        } catch (InvalidInputException e) {
            // A malformed id gets the same answer as a missing or forbidden document.
            throw new DocumentUnavailableException();
        }
        IssueService issue = services.issue();

        IssuedCopy copy = services.gate().run(() -> issue.issue(caller, documentId), IssuedCopy::abandon);

        StreamingOutput stream = copy::writeTo;
        String fileName = "doctrace-" + copy.distributionId().toString().substring(0, 8) + ".pdf";
        return Response.ok(stream, PDF)
                .header(HttpHeaders.CONTENT_LENGTH, copy.size())
                .header("Content-Disposition", "attachment; filename=\"" + fileName + "\"")
                .build();
    }
}
