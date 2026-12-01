package com.doctrace.api.auth;

import jakarta.ws.rs.HttpMethod;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

/** Structural test over REAL compiled REST resources, not synthetic example classes. */
class RestEndpointAnnotationTest {
    @Test void everyRestEndpointMethodHasExactlyOneExplicitPolicy() throws Exception {
        Path compiledRoot = Path.of("target", "classes");
        assertTrue(Files.isDirectory(compiledRoot), "Run from doctrace-api Maven module directory");
        List<String> violations = new ArrayList<>();
        int methods = 0;
        try (Stream<Path> found = Files.walk(compiledRoot)) {
            for (Path file : found.filter(p -> p.toString().endsWith(".class")).toList()) {
                String className = compiledRoot.relativize(file).toString()
                        .replace(java.io.File.separatorChar, '.')
                        .replaceAll("\\.class$", "");
                if (className.startsWith("META-INF.") || className.endsWith("package-info")
                        || className.equals("module-info")) continue;
                Class<?> type = Class.forName(className, false, Thread.currentThread().getContextClassLoader());
                if (!type.isAnnotationPresent(jakarta.ws.rs.Path.class)) continue;
                for (Method method : type.getMethods()) {
                    boolean route = Stream.of(method.getAnnotations()).anyMatch(a ->
                            a.annotationType().isAnnotationPresent(HttpMethod.class));
                    if (!route && !method.isAnnotationPresent(jakarta.ws.rs.Path.class)) continue;
                    methods++;
                    if (RestAuthorizationRules.policyCount(method) != 1) {
                        violations.add(type.getSimpleName() + "." + method.getName()
                                + " must have exactly one method-level security annotation");
                    }
                }
            }
        }
        assertTrue(methods > 0, "No Jakarta REST endpoints scanned: test would provide a false green");
        assertTrue(violations.isEmpty(), String.join("; ", violations));
    }
}
