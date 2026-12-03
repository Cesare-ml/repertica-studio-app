package com.repertica.studio;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/** A bounded, capability-protected transfer to an app-private temporary file. */
final class BlobTransfer {
    static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final int MAX_CHUNK_CHARS = 32768;
    private final File cacheDir;
    private String capability;
    private File file;
    private FileOutputStream output;
    private long expected;
    private long written;

    BlobTransfer(File cacheDir) { this.cacheDir = cacheDir; }

    synchronized void activate(String key) {
        reset();
        capability = key;
    }

    synchronized void invalidate() {
        reset();
        capability = null;
    }

    synchronized boolean begin(String key, long length) {
        if (!authorized(key) || file != null || length < 0 || length > MAX_BYTES) return false;
        try {
            file = File.createTempFile("studio-download-", ".tmp", cacheDir);
            output = new FileOutputStream(file);
            expected = length;
            written = 0;
            return true;
        } catch (IOException e) {
            reset();
            return false;
        }
    }

    synchronized boolean append(String key, String encoded) {
        if (!authorized(key) || output == null || encoded == null || encoded.length() > MAX_CHUNK_CHARS) return false;
        try {
            byte[] data = Base64.getDecoder().decode(encoded);
            if (data.length == 0 || data.length > expected - written) { reset(); return false; }
            output.write(data);
            written += data.length;
            return true;
        } catch (IllegalArgumentException | IOException e) {
            reset();
            return false;
        }
    }

    synchronized File finish(String key) {
        if (!authorized(key) || output == null) return null;
        if (written != expected) { reset(); return null; }
        try {
            output.close();
            output = null;
            File result = file;
            file = null;
            expected = written = 0;
            return result;
        } catch (IOException e) { reset(); return null; }
    }

    synchronized void cancel(String key) { if (authorized(key)) reset(); }

    synchronized boolean isAuthorized(String key) { return authorized(key); }

    private boolean authorized(String key) {
        if (capability == null || key == null || key.length() != capability.length()) return false;
        return MessageDigest.isEqual(capability.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8));
    }

    private void reset() {
        if (output != null) try { output.close(); } catch (IOException ignored) { }
        if (file != null) file.delete();
        output = null;
        file = null;
        expected = written = 0;
    }
}
