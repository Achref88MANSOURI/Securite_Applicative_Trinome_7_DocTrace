package com.doctrace.api.resource;

import com.doctrace.api.auth.SanitizedExceptionMapper;
import com.doctrace.api.bootstrap.DocTraceConfig;
import com.doctrace.api.bootstrap.DocTraceServices;
import com.doctrace.api.web.ErrorMapper;
import com.doctrace.api.web.SecurityHeadersFilter;
import com.doctrace.api.web.ThrowableFallbackMapper;
import jakarta.ws.rs.ext.ExceptionMapper;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.Role;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import javax.crypto.spec.SecretKeySpec;
import org.jboss.resteasy.mock.MockDispatcherFactory;
import org.jboss.resteasy.mock.MockHttpRequest;
import org.jboss.resteasy.spi.Dispatcher;

/**
 * The REST layer on RESTEasy's in-memory dispatcher (the runtime WildFly uses), with the
 * real services, throwaway keys in a temporary folder, and the test identity filter.
 */
public final class RestHarness implements AutoCloseable {

    static final UserId PUBLISHER = new UserId("publisher-1");
    static final UserId READER = new UserId("reader-a");
    static final UserId READER_B = new UserId("reader-b");
    static final UserId AUDITOR = new UserId("auditor-1");

    final DocTraceServices services;
    private final Dispatcher dispatcher;

    private RestHarness(DocTraceConfig config) {
        services = DocTraceServices.build(config, Clock.systemUTC(), Executors.defaultThreadFactory());
        dispatcher = MockDispatcherFactory.createDispatcher();
        dispatcher.getRegistry().addSingletonResource(new DocumentResource(services));
        dispatcher.getRegistry().addSingletonResource(new FingerprintResource(services));
        dispatcher.getProviderFactory().registerProviderInstance(new TestIdentityFilter());
        dispatcher.getProviderFactory().registerProviderInstance(new SecurityHeadersFilter());
        // The same exception mappers WildFly discovers: the shared one for Exception, ours for
        // DocTraceException, and the fallback for JVM errors.
        dispatcher.getProviderFactory().registerProviderInstance(new SanitizedExceptionMapper());
        dispatcher.getProviderFactory().registerProviderInstance(new ErrorMapper());
        dispatcher.getProviderFactory().registerProviderInstance(new ThrowableFallbackMapper());
        account(PUBLISHER, Role.PUBLISHER);
        account(READER, Role.READER);
        account(READER_B, Role.READER);
        account(AUDITOR, Role.AUDITOR);
    }

    /** Keys configured; uploads scanned by the default (unavailable) scanner unless {@code devSkipScan}. */
    static RestHarness withKeys(Path dir, boolean devSkipScan) {
        Map<String, String> props = keystoreProperties(dir);
        if (devSkipScan) {
            props.put(DocTraceConfig.ALLOW_UNSCANNED_UPLOADS, "true");
        }
        return new RestHarness(DocTraceConfig.from(props::get));
    }

    /** No keystore configured at all. */
    static RestHarness withoutKeys() {
        return new RestHarness(DocTraceConfig.from(name -> null));
    }

    /** Writes a throwaway PKCS12 keystore and its password file, and returns the matching properties. */
    public static Map<String, String> keystoreProperties(Path dir) {
        try {
            SecureRandom random = new SecureRandom();
            char[] password = "throwaway-test-password".toCharArray();
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(null, password);
            for (String alias : List.of("doctrace-kek", "doctrace-hmac")) {
                byte[] raw = new byte[32];
                random.nextBytes(raw);
                store.setEntry(alias, new KeyStore.SecretKeyEntry(new SecretKeySpec(raw, "AES")),
                        new KeyStore.PasswordProtection(password));
            }
            Path keystore = dir.resolve("keys.p12").toAbsolutePath();
            try (OutputStream out = Files.newOutputStream(keystore)) {
                store.store(out, password);
            }
            Path passwordFile = dir.resolve("keystore.password").toAbsolutePath();
            Files.writeString(passwordFile, new String(password) + "\n", StandardCharsets.UTF_8);
            Map<String, String> props = new HashMap<>();
            props.put(DocTraceConfig.KEYSTORE, keystore.toString());
            props.put(DocTraceConfig.PASSWORD_FILE, passwordFile.toString());
            return props;
        } catch (Exception e) {
            throw new IllegalStateException("Could not create test keys", e);
        }
    }

    void account(UserId user, Role role) {
        services.accounts().save(new Account(user, EnumSet.of(role), new ConfidentialityLevel(2), true));
    }

    /** The exception mapper the runtime would pick for this exception type. */
    <T extends Throwable> ExceptionMapper<T> exceptionMapperFor(Class<T> type) {
        return dispatcher.getProviderFactory().getExceptionMapper(type);
    }

    TextResponse call(MockHttpRequest request) {
        TextResponse response = new TextResponse();
        dispatcher.invoke(request, response);
        return response;
    }

    TextResponse get(String path, UserId user) {
        try {
            MockHttpRequest request = MockHttpRequest.get(path);
            if (user != null) {
                request.header(TestIdentityFilter.HEADER, user.value());
            }
            return call(request);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    TextResponse post(String path, UserId user, String contentType, byte[] body) {
        try {
            MockHttpRequest request = MockHttpRequest.post(path).contentType(contentType).content(body);
            if (user != null) {
                request.header(TestIdentityFilter.HEADER, user.value());
            }
            return call(request);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        services.close();
    }
}
