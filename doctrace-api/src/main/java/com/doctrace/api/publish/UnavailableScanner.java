package com.doctrace.api.publish;

/**
 * The default scanner while no antivirus is connected: it never says CLEAN, so every
 * publication is refused (SR-05: antivirus unavailable means the file is refused).
 */
public final class UnavailableScanner implements MalwareScanner {

    @Override
    public ScanResult scan(byte[] content) {
        return ScanResult.UNAVAILABLE;
    }
}
