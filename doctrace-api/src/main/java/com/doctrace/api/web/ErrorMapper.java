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
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.security.keys.KeyUnavailableException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Turns every exception into a fixed response (SR-16): status and code only, never a stack
 * trace, a message or a value from the request. Unknown exceptions become 500 and are
 * logged on the server only.
 */
@Provider
public class ErrorMapper implements ExceptionMapper<Throwable> {

    private static final Logger LOG = Logger.getLogger(ErrorMapper.class.getName());

    @Override
    public Response toResponse(Throwable error) {
        return map(error).build();
    }

    private static Response.ResponseBuilder map(Throwable error) {
        return switch (error) {
            case NotAuthenticatedException e -> ApiError.UNAUTHENTICATED.response()
                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            case DocumentUnavailableException e -> ApiError.NOT_FOUND.response();
            case PublicationRefusedException e -> ApiError.FORBIDDEN.response();
            case VerificationRefusedException e -> ApiError.FORBIDDEN.response();
            case PayloadTooLargeException e -> ApiError.PAYLOAD_TOO_LARGE.response();
            case FileRejectedException e -> "TOO_LARGE".equals(e.reasonCode())
                    ? ApiError.PAYLOAD_TOO_LARGE.response()
                    : ApiError.FILE_REJECTED.response(e.reasonCode());
            case IssueFailedException e when e.reason() == FailureReason.STEGANOGRAPHY_NOT_IMPLEMENTED ->
                    ApiError.FILE_REJECTED.response(e.reason().name());
            case IssueFailedException e -> unavailable(5);
            case CapacityException e when e.kind() == CapacityException.Kind.QUOTA ->
                    ApiError.TOO_MANY_REQUESTS.response().header(HttpHeaders.RETRY_AFTER, e.retryAfterSeconds());
            case CapacityException e -> unavailable(e.retryAfterSeconds());
            case ScannerUnavailableException e -> unavailable(30);
            case NotConfiguredException e -> unavailable(60);
            case KeyUnavailableException e -> unavailable(60);
            case VerificationFailedException e -> unavailable(5);
            case InvalidInputException e -> ApiError.INVALID_REQUEST.response();
            case WebApplicationException e -> fromStatus(e.getResponse().getStatus(), e);
            default -> {
                LOG.log(Level.WARNING, "Unexpected error while serving a request", error);
                yield ApiError.INTERNAL_ERROR.response();
            }
        };
    }

    /** Errors raised by the JAX-RS runtime itself (unknown route, wrong method, media type...). */
    private static Response.ResponseBuilder fromStatus(int status, Throwable error) {
        return switch (status) {
            case 400 -> ApiError.INVALID_REQUEST.response();
            case 401 -> ApiError.UNAUTHENTICATED.response().header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            case 403 -> ApiError.FORBIDDEN.response();
            case 404 -> ApiError.NOT_FOUND.response();
            case 405 -> ApiError.METHOD_NOT_ALLOWED.response();
            case 406 -> ApiError.NOT_ACCEPTABLE.response();
            case 413 -> ApiError.PAYLOAD_TOO_LARGE.response();
            case 415 -> ApiError.UNSUPPORTED_MEDIA_TYPE.response();
            default -> {
                if (status >= 400 && status < 500) {
                    yield ApiError.INVALID_REQUEST.response();
                }
                LOG.log(Level.WARNING, "Unexpected error while serving a request", error);
                yield ApiError.INTERNAL_ERROR.response();
            }
        };
    }

    private static Response.ResponseBuilder unavailable(long retryAfterSeconds) {
        return ApiError.SERVICE_UNAVAILABLE.response().header(HttpHeaders.RETRY_AFTER, retryAfterSeconds);
    }
}
