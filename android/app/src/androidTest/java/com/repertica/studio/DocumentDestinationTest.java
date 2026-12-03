package com.repertica.studio;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.Uri;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class DocumentDestinationTest {
    @Test public void rejectsFileAndOwnCaptureUrisForBothSavePaths() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        MainActivity activity = (MainActivity) instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        File destination = File.createTempFile("capture-", ".jpg", activity.getCacheDir());
        Files.write(destination.toPath(), "untouched".getBytes(StandardCharsets.UTF_8));
        Uri[] rejected = { Uri.fromFile(destination), new Uri.Builder().scheme("content").authority(activity.getPackageName() + ".capture").appendPath(destination.getName()).build() };
        Field blobField = MainActivity.class.getDeclaredField("pendingBlob"); blobField.setAccessible(true);
        Field urlField = MainActivity.class.getDeclaredField("pendingDownload"); urlField.setAccessible(true);
        try {
            Method allowed = MainActivity.class.getDeclaredMethod("isDocumentDestination", Uri.class); allowed.setAccessible(true);
            assertEquals(true, allowed.invoke(activity, Uri.parse("content://documents.example/document/1")));
            assertEquals(false, allowed.invoke(activity, Uri.parse("content:///document/1")));
            for (Uri uri : rejected) {
                assertEquals(false, allowed.invoke(activity, uri));
                File blob = File.createTempFile("fixture-blob-", ".tmp", activity.getCacheDir());
                Files.write(blob.toPath(), "payload".getBytes(StandardCharsets.UTF_8));
                instrumentation.runOnMainSync(() -> {
                    try { blobField.set(activity, blob); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
                    activity.onActivityResult(102, Activity.RESULT_OK, new Intent().setData(uri));
                });
                assertFalse("Rejected blob temp must be removed", blob.exists());
                assertEquals("untouched", new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
                instrumentation.runOnMainSync(() -> {
                    try { urlField.set(activity, BuildConfig.STUDIO_ORIGIN + "/synthetic"); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
                    activity.onActivityResult(102, Activity.RESULT_OK, new Intent().setData(uri));
                });
                assertNull(urlField.get(activity));
                assertEquals("untouched", new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
            }
        } finally { destination.delete(); instrumentation.runOnMainSync(activity::finish); }
    }
}
