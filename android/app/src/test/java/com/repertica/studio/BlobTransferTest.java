package com.repertica.studio;

import static org.junit.Assert.*;
import java.io.File;
import java.nio.file.Files;
import java.util.Base64;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class BlobTransferTest {
    @Rule public TemporaryFolder cache = new TemporaryFolder();
    private static String encode(String text) { return Base64.getEncoder().encodeToString(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }

    @Test public void acceptsOnlyCurrentCapabilityAndReturnsExactBytes() throws Exception {
        BlobTransfer transfer = new BlobTransfer(cache.getRoot());
        transfer.activate("page-secret");
        assertFalse(transfer.begin("other", 5));
        assertTrue(transfer.begin("page-secret", 5));
        assertFalse(transfer.append("other", encode("hello")));
        assertTrue(transfer.append("page-secret", encode("hel")));
        assertTrue(transfer.append("page-secret", encode("lo")));
        File file = transfer.finish("page-secret");
        assertNotNull(file);
        assertArrayEquals("hello".getBytes(java.nio.charset.StandardCharsets.UTF_8), Files.readAllBytes(file.toPath()));
    }

    @Test public void invalidatesInFlightDataAndRejectsStaleCapability() {
        BlobTransfer transfer = new BlobTransfer(cache.getRoot());
        transfer.activate("old");
        assertTrue(transfer.begin("old", 4));
        assertTrue(transfer.append("old", encode("data")));
        transfer.activate("new");
        assertEquals(0, cache.getRoot().listFiles().length);
        assertNull(transfer.finish("old"));
        assertFalse(transfer.begin("old", 0));
        assertTrue(transfer.begin("new", 0));
        assertNotNull(transfer.finish("new"));
    }

    @Test public void enforcesLengthAndRejectsMalformedChunks() {
        BlobTransfer transfer = new BlobTransfer(cache.getRoot());
        transfer.activate("secret");
        assertFalse(transfer.begin("secret", -1));
        assertFalse(transfer.begin("secret", BlobTransfer.MAX_BYTES + 1));
        assertTrue(transfer.begin("secret", 1));
        assertFalse(transfer.append("secret", encode("two")));
        assertEquals(0, cache.getRoot().listFiles().length);
        assertTrue(transfer.begin("secret", 1));
        assertFalse(transfer.append("secret", "%%%"));
        assertTrue(transfer.begin("secret", 2));
        assertTrue(transfer.append("secret", encode("x")));
        assertNull(transfer.finish("secret"));
        assertEquals(0, cache.getRoot().listFiles().length);
    }
}
