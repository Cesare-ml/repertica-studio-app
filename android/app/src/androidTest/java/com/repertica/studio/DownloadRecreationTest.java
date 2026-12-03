package com.repertica.studio;

import static org.junit.Assert.*;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class DownloadRecreationTest {
    private static Field field(String name) throws Exception { Field f = MainActivity.class.getDeclaredField(name); f.setAccessible(true); return f; }
    @Test public void selectedBlobSurvivesRecreationAndCanBeSaved() throws Exception {
        Field blobField = field("pendingBlob"), pickerField = field("blobPickerPending");
        byte[] content = "synthetic attachment after recreation".getBytes(StandardCharsets.UTF_8);
        AtomicReference<File> blob = new AtomicReference<>();
        Uri uri = new Uri.Builder().scheme("content").authority(InstrumentationRegistry.getInstrumentation().getContext().getPackageName() + ".destination")
            .appendPath("test-document-" + UUID.randomUUID() + ".tmp").build();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    File file = File.createTempFile("studio-download-", ".tmp", activity.getCacheDir());
                    Files.write(file.toPath(), content); blob.set(file);
                    blobField.set(activity, file); pickerField.setBoolean(activity, true);
                    try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "w")) { assertNotNull(out); }
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                try {
                    assertTrue("Temporary file removed during recreation", blob.get().exists());
                    assertEquals(blob.get(), blobField.get(activity));
                    assertTrue(pickerField.getBoolean(activity));
                    activity.onActivityResult(102, Activity.RESULT_OK, new Intent().setData(uri));
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            long deadline = System.currentTimeMillis() + 15000;
            while (blob.get().exists() && System.currentTimeMillis() < deadline) Thread.sleep(50);
            assertFalse("Transfer did not finish", blob.get().exists());
            try (InputStream input = InstrumentationRegistry.getInstrumentation().getContext().getContentResolver().openInputStream(uri);
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                assertNotNull(input); byte[] buffer = new byte[128]; int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer,0,count);
                assertArrayEquals(content, output.toByteArray());
            }
        } finally { InstrumentationRegistry.getInstrumentation().getContext().getContentResolver().delete(uri, null, null); }
    }
    @Test public void oldPendingBlobSurvivesCleanupAndCancellationDeletesIt() throws Exception {
        Field blobField = field("pendingBlob"), pickerField = field("blobPickerPending");
        AtomicReference<File> blob = new AtomicReference<>(), unrelated = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> { try {
                File selected = File.createTempFile("studio-download-", ".tmp", activity.getCacheDir());
                File stale = File.createTempFile("studio-download-", ".tmp", activity.getCacheDir());
                Files.write(selected.toPath(), "pending".getBytes(StandardCharsets.UTF_8));
                Files.write(stale.toPath(), "stale".getBytes(StandardCharsets.UTF_8));
                long old = System.currentTimeMillis() - 48L * 60 * 60 * 1000;
                assertTrue("Could not age pending fixture", selected.setLastModified(old));
                assertTrue("Could not age unrelated fixture", stale.setLastModified(old));
                blob.set(selected); unrelated.set(stale);
                blobField.set(activity, selected); pickerField.setBoolean(activity, true);
            } catch (Exception e) { throw new RuntimeException(e); } });
            scenario.recreate();
            scenario.onActivity(activity -> { try {
                assertTrue("Pending blob was deleted by age cleanup", blob.get().exists());
                assertFalse("Unrelated stale blob was not cleaned", unrelated.get().exists());
                assertEquals(blob.get(), blobField.get(activity));
                activity.onActivityResult(102, Activity.RESULT_CANCELED, null);
                assertNull(blobField.get(activity));
                assertFalse(pickerField.getBoolean(activity));
                assertFalse("Cancelled blob was not removed", blob.get().exists());
            } catch (Exception e) { throw new RuntimeException(e); } });
        } finally {
            if (blob.get() != null) blob.get().delete();
            if (unrelated.get() != null) unrelated.get().delete();
        }
    }
    @Test public void pendingHttpSelectionSurvivesRecreationAndCancellationClearsIt() throws Exception {
        Field urlField = field("pendingDownload"); String url = BuildConfig.STUDIO_ORIGIN + "/synthetic-export";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> { try { urlField.set(activity, url); } catch (Exception e) { throw new RuntimeException(e); } });
            scenario.recreate();
            scenario.onActivity(activity -> { try {
                assertEquals(url, urlField.get(activity));
                activity.onActivityResult(102, Activity.RESULT_CANCELED, null);
                assertNull(urlField.get(activity));
            } catch (Exception e) { throw new RuntimeException(e); } });
        }
    }
}
