package com.doctrace.api.web;

import com.doctrace.api.auth.ProblemResponses;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Last line of defence (SR-16). Every Exception is handled by a closer mapper (ErrorMapper for
 * our own, SanitizedExceptionMapper for the rest), so this one only sees JVM errors such as
 * StackOverflowError. Without it they would reach the servlet container, whose error page can
 * show a stack trace. The response is a bare 500; only the error's class is logged.
 */
@Provider
public class ThrowableFallbackMapper implements ExceptionMapper<Throwable> {

    private static final Logger LOG = Logger.getLogger(ThrowableFallbackMapper.class.getName());

    @Override
    public Response toResponse(Throwable error) {
        LOG.log(Level.SEVERE, "DOC_TRACE_API_ERROR category={0}", error.getClass().getName());
        return ProblemResponses.problem(500, "Internal Server Error");
    }
}
