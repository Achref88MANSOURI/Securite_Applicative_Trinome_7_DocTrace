package com.doctrace.api.publish;

import java.util.logging.Logger;

/**
 * DEVELOPMENT ONLY. Used only when the system property
 * {@code doctrace.dev.allowUnscannedUploads} is exactly {@code true}. It reports every file
 * as clean without scanning it, logs a warning each time, and every publication it lets
 * through is marked SCAN_SKIPPED_DEV in the audit log. Never enable it in production.
 */
public final class DevSkipScanner implements MalwareScanner {

    private static final Logger LOG = Logger.getLogger(DevSkipScanner.class.getName());

    @Override
    public ScanResult scan(byte[] content) {
        LOG.warning("DEVELOPMENT MODE: antivirus scan skipped for an upload (doctrace.dev.allowUnscannedUploads=true)");
        return ScanResult.CLEAN;
    }

    @Override
    public boolean skipsScanning() {
        return true;
    }
}
