package com.doctrace.api.bootstrap;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import jakarta.enterprise.concurrent.ManagedThreadFactory;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.logging.Logger;

/**
 * Builds {@link DocTraceServices} once per deployment. Threads for the job gate come from
 * the container's managed thread factory (Jakarta Concurrency) when there is one.
 */
@ApplicationScoped
public class DocTraceProducer {

    private static final Logger LOG = Logger.getLogger(DocTraceProducer.class.getName());

    @Resource
    private ManagedThreadFactory managedThreads;

    private DocTraceServices services;

    @PostConstruct
    void start() {
        ThreadFactory threads = managedThreads != null ? managedThreads : Executors.defaultThreadFactory();
        services = DocTraceServices.build(DocTraceConfig.fromSystemProperties(), Clock.systemUTC(), threads);
        services.unavailableReason().ifPresent(reason ->
                LOG.severe("DocTrace is NOT serving documents: " + reason));
        if (services.scanningSkipped()) {
            LOG.warning("DEVELOPMENT MODE: uploads are published WITHOUT antivirus scanning. Never use in production.");
        }
    }

    @Produces
    DocTraceServices services() {
        return services;
    }

    @PreDestroy
    void stop() {
        if (services != null) {
            services.close();
        }
    }
}
