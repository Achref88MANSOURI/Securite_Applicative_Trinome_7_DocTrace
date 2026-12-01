package com.doctrace.api.web;

import com.doctrace.api.bootstrap.NotConfiguredException;
import com.doctrace.api.capacity.CapacityException;
import com.doctrace.api.issue.DocumentUnavailableException;
import com.doctrace.api.issue.IssueFailedException;
import com.doctrace.api.publish.FileRejectedException;
import com.doctrace.api.publish.PublicationRefusedException;
import com.doctrace.api.publish.ScannerUnavailableException;
import com.doctrace.api.verify.VerificationFailedException;
import com.doctrace.api.verify.VerificationRefusedException;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.error.DocTraceException;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.security.keys.KeyUnavailableException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Maps DocTrace's own exceptions (every one extends {@link DocTraceException}) to their real
 * status, as Problem Details (SR-16). Being typed on DocTraceException, it is the closest
 * mapper for our exceptions, so the shared {@code SanitizedExceptionMapper} (typed on
 * Exception) cannot turn them into 500s; that mapper still handles everything else, and
 * {@link ThrowableFallbackMapper} handles JVM errors.
 *
 * <p>A DocTraceException with no mapping below becomes a bare 500 and is logged on the server only.
 */
@Provider
public class ErrorMapper implements ExceptionMapper<DocTraceException> {

    private static final Logger LOG = Logger.getLogger(ErrorMapper.class.getName());

    @Override
    public Response toResponse(DocTraceException error) {
        return switch (error) {
            case NotAuthenticatedException e -> Response.fromResponse(ApiError.UNAUTHENTICATED.response())
                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
            case DocumentUnavailableException e -> ApiError.NOT_FOUND.response();
            case PublicationRefusedException e -> ApiError.FORBIDDEN.response();
            case VerificationRefusedException e -> ApiError.FORBIDDEN.response();
            case PayloadTooLargeException e -> ApiError.PAYLOAD_TOO_LARGE.response();
            case FileRejectedException e -> "TOO_LARGE".equals(e.reasonCode())
                    ? ApiError.PAYLOAD_TOO_LARGE.response()
                    : ApiError.FILE_REJECTED.withReason(e.reasonCode());
            case IssueFailedException e when e.reason() == FailureReason.STEGANOGRAPHY_NOT_IMPLEMENTED ->
                    ApiError.FILE_REJECTED.withReason(e.reason().name());
            case IssueFailedException e -> ApiError.SERVICE_UNAVAILABLE.withRetryAfter(5);
            case CapacityException e when e.kind() == CapacityException.Kind.QUOTA ->
                    ApiError.TOO_MANY_REQUESTS.withRetryAfter(e.retryAfterSeconds());
            case CapacityException e -> ApiError.SERVICE_UNAVAILABLE.withRetryAfter(e.retryAfterSeconds());
            case ScannerUnavailableException e -> ApiError.SERVICE_UNAVAILABLE.withRetryAfter(30);
            case NotConfiguredException e -> ApiError.SERVICE_UNAVAILABLE.withRetryAfter(60);
            case KeyUnavailableException e -> ApiError.SERVICE_UNAVAILABLE.withRetryAfter(60);
            case VerificationFailedException e -> ApiError.SERVICE_UNAVAILABLE.withRetryAfter(5);
            case InvalidInputException e -> ApiError.INVALID_REQUEST.response();
            default -> {
                LOG.log(Level.WARNING, "Unmapped DocTrace exception while serving a request", error);
                yield ApiError.INTERNAL_ERROR.response();
            }
        };
    }
}
