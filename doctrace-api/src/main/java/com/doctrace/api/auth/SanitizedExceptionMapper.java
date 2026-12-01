package com.doctrace.api.auth;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.logging.Level;
import java.util.logging.Logger;

/** No stack traces, paths, SQL, tokens or exception messages in API responses. */
@Provider
public class SanitizedExceptionMapper implements ExceptionMapper<Exception> {
    private static final Logger LOGGER = Logger.getLogger(SanitizedExceptionMapper.class.getName());

    @Override
    public Response toResponse(Exception error) {
        int status = error instanceof WebApplicationException http
                ? http.getResponse().getStatus() : 500;
        if (status < 400 || status > 599) status = 500;
        if (status >= 500) {
            // Server-side error category only; don't log messages containing user-supplied values.
            LOGGER.log(Level.SEVERE, "DOC_TRACE_API_ERROR category={0}", error.getClass().getName());
        }
        String title = switch (status) {
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 405 -> "Method Not Allowed";
            case 413 -> "Content Too Large";
            case 429 -> "Too Many Requests";
            case 503 -> "Service Unavailable";
            default -> status >= 500 ? "Internal Server Error" : "Request Failed";
        };
        return ProblemResponses.problem(status, title);
    }
}
