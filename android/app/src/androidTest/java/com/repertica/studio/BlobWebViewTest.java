package com.repertica.studio;

import static org.junit.Assert.*;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Synthetic same-origin fixture. Run with the emulator network disabled. */
@RunWith(AndroidJUnit4.class)
public class BlobWebViewTest {
    @Test public void detachedBlobDownloadReachesAndroidDocumentDestination() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Intent launch = new Intent(instrumentation.getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity activity = instrumentation.startActivitySync(launch);
        File destination = File.createTempFile("capture-", ".jpg", activity.getCacheDir());
        Uri destinationUri = new Uri.Builder().scheme("content").authority(activity.getPackageName() + ".capture")
            .appendPath(destination.getName()).build();
        Intent result = new Intent().setData(destinationUri);
        IntentFilter pickerFilter = new IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
        pickerFilter.addCategory(Intent.CATEGORY_OPENABLE);
        pickerFilter.addDataType("*/*");
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(pickerFilter,
            new Instrumentation.ActivityResult(Activity.RESULT_OK, result), true);
        try {
            WebView web = findWebView(activity.findViewById(android.R.id.content));
            assertNotNull(web);
            loadFixture(instrumentation, web);
            long deadline = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < deadline && !"true".equals(evaluate(instrumentation, web, "Boolean(window.__reperticaBlobState)"))) {
                Thread.sleep(100);
            }
            assertEquals("URL=" + evaluate(instrumentation, web, "location.href") + " origin=" + evaluate(instrumentation, web, "location.origin")
                + " ready=" + evaluate(instrumentation, web, "document.readyState"),
                "true", evaluate(instrumentation, web, "Boolean(window.__reperticaBlobState)"));
            evaluate(instrumentation, web, "(function(){let a=document.createElement('a');a.href=URL.createObjectURL(new Blob(['file prova'],{type:'text/plain'}));a.download='prova.txt';a.click();return true})()");
            deadline = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < deadline && destination.length() == 0) Thread.sleep(100);
            assertTrue("System document picker was not requested", monitor.getHits() > 0);
            assertEquals("file prova", new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
        } finally {
            instrumentation.removeMonitor(monitor);
            destination.delete();
            instrumentation.runOnMainSync(activity::finish);
        }
    }

    @Test public void firstPartyBlobPreviewWorksOnlyInSubframes() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Activity activity = instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(), MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            WebView web = findWebView(activity.findViewById(android.R.id.content));
            assertNotNull(web);
            AtomicReference<WebViewClient> clientRef = new AtomicReference<>();
            instrumentation.runOnMainSync(() -> clientRef.set(web.getWebViewClient()));
            WebViewClient client = clientRef.get();
            assertFalse(client.shouldOverrideUrlLoading(web, request("blob:https://studio.repertica.com/a", false)));
            assertTrue(client.shouldOverrideUrlLoading(web, request("blob:https://studio.repertica.com/a", true)));
            assertTrue(client.shouldOverrideUrlLoading(web, request("blob:https://untrusted.example/a", false)));
            assertTrue(client.shouldOverrideUrlLoading(web, request("blob:https://studio.repertica.com@untrusted.example/a", false)));
            loadFixture(instrumentation, web);
            long deadline = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < deadline && !"true".equals(evaluate(instrumentation, web, "Boolean(window.__reperticaBlobState)"))) Thread.sleep(100);
            assertEquals("true", evaluate(instrumentation, web, "Boolean(window.__reperticaBlobState)"));
            evaluate(instrumentation, web, "(function(){window.__previewReady=false;window.addEventListener('message',function(e){if(e.data==='studio-preview-ok') window.__previewReady=true;});let frame=document.createElement('iframe');frame.setAttribute('sandbox','allow-scripts');frame.src=URL.createObjectURL(new Blob(['<html><script>parent.postMessage(\"studio-preview-ok\",\"*\")</script></html>'],{type:'text/html'}));document.body.appendChild(frame);return true;})()");
            deadline = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < deadline && !"true".equals(evaluate(instrumentation, web, "Boolean(window.__previewReady)"))) Thread.sleep(100);
            assertEquals("true", evaluate(instrumentation, web, "Boolean(window.__previewReady)"));
        } finally { instrumentation.runOnMainSync(activity::finish); }
    }

    private static WebResourceRequest request(String url, boolean mainFrame) {
        return new WebResourceRequest() {
            @Override public Uri getUrl() { return Uri.parse(url); }
            @Override public boolean isForMainFrame() { return mainFrame; }
            @Override public boolean isRedirect() { return false; }
            @Override public boolean hasGesture() { return false; }
            @Override public String getMethod() { return "GET"; }
            @Override public Map<String, String> getRequestHeaders() { return Collections.emptyMap(); }
        };
    }

    private static void loadFixture(Instrumentation instrumentation, WebView web) {
        instrumentation.runOnMainSync(() -> {
            web.stopLoading();
            WebViewClient original = web.getWebViewClient();
            web.setWebViewClient(new WebViewClient() {
                @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    if (request.isForMainFrame() && "https://studio.repertica.com/test/".equals(request.getUrl().toString())) {
                        byte[] html = "<!doctype html><html><body>fixture</body></html>".getBytes(StandardCharsets.UTF_8);
                        return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(html));
                    }
                    return original.shouldInterceptRequest(view, request);
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    return original.shouldOverrideUrlLoading(view, request);
                }
                @Override public void onPageStarted(WebView view, String url, Bitmap icon) { original.onPageStarted(view, url, icon); }
                @Override public void onPageFinished(WebView view, String url) { original.onPageFinished(view, url); }
            });
            web.loadUrl("https://studio.repertica.com/test/");
        });
    }

    private static String evaluate(Instrumentation instrumentation, WebView web, String script) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> web.evaluateJavascript(script, value -> { result.set(value); latch.countDown(); }));
        assertTrue("JavaScript evaluation timed out", latch.await(20, TimeUnit.SECONDS));
        return result.get();
    }

    private static WebView findWebView(View root) {
        if (root instanceof WebView) return (WebView) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                WebView found = findWebView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
