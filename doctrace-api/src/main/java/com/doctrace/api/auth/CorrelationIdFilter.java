package com.doctrace.api.auth;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;
import java.io.IOException;
import java.util.UUID;

/** Unique server-issued request identifier, never copied from an untrusted HTTP header. */
@Provider
@Priority(Priorities.AUTHENTICATION - 10)
public class CorrelationIdFilter implements ContainerRequestFilter, ContainerResponseFilter {
    public static final String PROPERTY = "doctrace.requestId";

    @Override
    public void filter(ContainerRequestContext request) {
        request.setProperty(PROPERTY, UUID.randomUUID().toString());
    }

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) throws IOException {
        Object requestId = request.getProperty(PROPERTY);
        if (requestId instanceof String id) response.getHeaders().putSingle("X-Request-ID", id);
        response.getHeaders().putSingle("Cache-Control", "no-store, private");
        response.getHeaders().putSingle("X-Content-Type-Options", "nosniff");
    }
}
