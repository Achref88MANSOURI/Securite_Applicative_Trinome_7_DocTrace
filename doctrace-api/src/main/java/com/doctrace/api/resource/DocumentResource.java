package com.doctrace.api.resource;

import com.doctrace.api.bootstrap.DocTraceServices;
import com.doctrace.api.capacity.Operation;
import com.doctrace.api.issue.DocumentUnavailableException;
import com.doctrace.api.issue.IssueService;
import com.doctrace.api.issue.IssuedCopy;
import com.doctrace.api.publish.PublicationRefusedException;
import com.doctrace.api.publish.PublicationService;
import com.doctrace.api.web.ApiError;
import com.doctrace.api.web.BoundedBody;
import com.doctrace.api.web.CallerIdentity;
import com.doctrace.api.web.JsonWriter;
import com.doctrace.core.DocTraceLimits;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.UserId;
import com.doctrace.core.id.DocumentId;
import com.doctrace.core.model.AccessGrant;
import com.doctrace.core.model.DocumentVersion;
import com.doctrace.security.access.RoleNames;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.JsonValue;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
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
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Publication and download of documents (spec 2.5). Each request: identity from the
 * security context, then the per-user quota, then the bounded body, then the job gate.
 */
@Path("/documents")
@RequestScoped
public class DocumentResource {

    private static final String PDF = "application/pdf";
    private static final long MAX_GRANT_REQUEST_BYTES = 2048;

    @Inject
    DocTraceServices services;

    /** For CDI. */
    public DocumentResource() {
    }

    public DocumentResource(DocTraceServices services) {
        this.services = services;
    }

    /** Lists owned documents and documents the caller can currently download. */
    @GET
    @RolesAllowed({RoleNames.PUBLISHER, RoleNames.READER})
    @Produces(MediaType.APPLICATION_JSON)
    public Response list(@Context SecurityContext security) {
        UserId caller = CallerIdentity.require(security);
        if (!services.accessPolicy().mayListDocuments(caller)) {
            throw new PublicationRefusedException();
        }
        List<Map<String, Object>> documents = services.accessPolicy().listVisibleDocuments(caller).stream()
                .map(document -> documentSummary(caller, document))
                .toList();
        return Response.ok(JsonWriter.write(documents), MediaType.APPLICATION_JSON_TYPE).build();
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

    /** Lists grant metadata for a document's publisher only. */
    @GET
    @RolesAllowed(RoleNames.PUBLISHER)
    @Path("/{id}/grants")
    @Produces(MediaType.APPLICATION_JSON)
    public Response grants(@Context SecurityContext security, @PathParam("id") String id) {
        UserId caller = CallerIdentity.require(security);
        DocumentId documentId = requireGrantManager(caller, id);
        Instant now = services.clock().instant();
        List<Map<String, Object>> grants = services.grants().findByDocument(documentId).stream()
                .map(grant -> grantSummary(grant, now))
                .toList();
        return Response.ok(JsonWriter.write(grants), MediaType.APPLICATION_JSON_TYPE).build();
    }

    /** Explicitly grants a configured reader/publisher access to the marked-copy operation. */
    @POST
    @RolesAllowed(RoleNames.PUBLISHER)
    @Path("/{id}/grants")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response createGrant(@Context SecurityContext security, @PathParam("id") String id,
            @HeaderParam(HttpHeaders.CONTENT_LENGTH) Long contentLength, InputStream body) {
        UserId caller = CallerIdentity.require(security);
        DocumentId documentId = requireGrantManager(caller, id);
        GrantRequest request = readGrantRequest(body, contentLength);
        UserId grantee = new UserId(request.grantee());
        if (!services.accessPolicy().mayReceiveGrant(grantee, documentId)) {
            throw new DocumentUnavailableException();
        }

        Instant now = services.clock().instant();
        if (services.grants().find(documentId, grantee).stream().anyMatch(grant -> grant.isActiveAt(now))) {
            return ApiError.CONFLICT.response();
        }
        AccessGrant grant = AccessGrant.of(documentId, grantee, now, request.expiresAt());
        services.grants().add(grant);
        return Response.status(Response.Status.CREATED)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(JsonWriter.write(grantSummary(grant, now)))
                .build();
    }

    /** Revokes a specific grant; the grant must belong to this publisher's document. */
    @DELETE
    @RolesAllowed(RoleNames.PUBLISHER)
    @Path("/{id}/grants/{grantId}")
    public Response revokeGrant(@Context SecurityContext security, @PathParam("id") String id,
            @PathParam("grantId") String grantId) {
        UserId caller = CallerIdentity.require(security);
        DocumentId documentId = requireGrantManager(caller, id);
        UUID grantUuid;
        try {
            grantUuid = UUID.fromString(grantId);
        } catch (IllegalArgumentException e) {
            throw new DocumentUnavailableException();
        }
        boolean belongsToDocument = services.grants().findByDocument(documentId).stream()
                .anyMatch(grant -> grant.grantId().equals(grantUuid));
        if (!belongsToDocument) {
            throw new DocumentUnavailableException();
        }
        services.grants().revoke(grantUuid, services.clock().instant());
        return Response.noContent().build();
    }

    private DocumentId requireGrantManager(UserId caller, String id) {
        DocumentId documentId = parseDocumentId(id);
        if (!services.accessPolicy().mayManageGrants(caller, documentId)) {
            throw new DocumentUnavailableException();
        }
        return documentId;
    }

    private static DocumentId parseDocumentId(String id) {
        try {
            return DocumentId.parse(id);
        } catch (InvalidInputException e) {
            throw new DocumentUnavailableException();
        }
    }

    private Map<String, Object> documentSummary(UserId caller, DocumentVersion document) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("documentId", document.documentId().toString());
        json.put("sizeBytes", document.sizeBytes());
        json.put("classification", document.classification().rank());
        json.put("publishedAt", document.publishedAt().toString());
        json.put("owned", document.owner().equals(caller));
        json.put("downloadable", services.accessPolicy().decideDownload(caller, document.documentId()).allowed());
        return json;
    }

    private static Map<String, Object> grantSummary(AccessGrant grant, Instant now) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("grantId", grant.grantId().toString());
        json.put("grantee", grant.grantee().toString());
        json.put("grantedAt", grant.grantedAt().toString());
        json.put("expiresAt", grant.expiresAt() == null ? null : grant.expiresAt().toString());
        json.put("revokedAt", grant.revokedAt() == null ? null : grant.revokedAt().toString());
        json.put("active", grant.isActiveAt(now));
        return json;
    }

    private static GrantRequest readGrantRequest(InputStream body, Long contentLength) {
        byte[] bytes = BoundedBody.read(body, contentLength, MAX_GRANT_REQUEST_BYTES);
        try (JsonReader reader = Json.createReader(new ByteArrayInputStream(bytes))) {
            JsonValue value = reader.readValue();
            if (value.getValueType() != JsonValue.ValueType.OBJECT) {
                throw new InvalidInputException("grant request is invalid");
            }
            JsonObject request = value.asJsonObject();
            if (!Set.of("grantee", "expiresAt").containsAll(request.keySet())
                    || !request.containsKey("grantee")
                    || request.get("grantee").getValueType() != JsonValue.ValueType.STRING) {
                throw new InvalidInputException("grant request is invalid");
            }
            String grantee = request.getString("grantee");
            Instant expiresAt = null;
            if (request.containsKey("expiresAt") && !request.isNull("expiresAt")) {
                if (request.get("expiresAt").getValueType() != JsonValue.ValueType.STRING) {
                    throw new InvalidInputException("grant expiry is invalid");
                }
                try {
                    expiresAt = Instant.parse(request.getString("expiresAt"));
                } catch (DateTimeParseException e) {
                    throw new InvalidInputException("grant expiry is invalid");
                }
            }
            return new GrantRequest(grantee, expiresAt);
        } catch (JsonException e) {
            throw new InvalidInputException("grant request is invalid");
        }
    }

    private record GrantRequest(String grantee, Instant expiresAt) {
    }
}
