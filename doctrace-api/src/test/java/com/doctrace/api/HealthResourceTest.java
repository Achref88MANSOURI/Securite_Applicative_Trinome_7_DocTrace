package com.doctrace.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.ApplicationPath;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

/**
 * Checks the declared contract of the health route. The response itself is built
 * by the JAX-RS runtime, which only exists inside WildFly, so it is not exercised here.
 */
class HealthResourceTest {

    @Test
    void applicationIsMountedAtRootOfTheApiContext() {
        ApplicationPath path = DocTraceApplication.class.getAnnotation(ApplicationPath.class);

        assertNotNull(path);
        assertEquals("/", path.value());
    }

    @Test
    void healthIsAPublicJsonGetAtSlashHealth() throws NoSuchMethodException {
        Path path = HealthResource.class.getAnnotation(Path.class);
        assertNotNull(path);
        assertEquals("/health", path.value());

        Method health = HealthResource.class.getMethod("health");
        assertTrue(health.isAnnotationPresent(GET.class));
        assertTrue(health.isAnnotationPresent(PermitAll.class));

        Produces produces = health.getAnnotation(Produces.class);
        assertNotNull(produces);
        assertArrayEquals(new String[] {MediaType.APPLICATION_JSON}, produces.value());
    }
}
