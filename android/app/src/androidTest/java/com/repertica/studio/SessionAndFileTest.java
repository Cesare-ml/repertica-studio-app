package com.repertica.studio;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.net.Uri;
import android.print.PrintJob;
import android.print.PrintJobId;
import android.print.PrintManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.os.SystemClock;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONArray;

/** Synthetic same-origin pages only; run on a disposable emulator with network disabled. */
@RunWith(AndroidJUnit4.class)
public class SessionAndFileTest {
    private static final String FIXTURE = "https://studio.repertica.com/test/android-session/";
    private static final String COOKIE = "studio_android_fixture";
    private static final String STORAGE = "studio.android.fixture.session";
    private static final String HTML = "<!doctype html><html><body>" +
        "<input id='file' type='file' accept='image/*'>" +
        "<input id='camera' type='file' accept='image/*' capture='environment'>" +
        "<script>window.fixtureReady=true; window.selection='waiting'; for(const id of ['file','camera']) {" +
        "document.getElementById(id).addEventListener('change',async e=>{" +
        "let f=e.target.files[0]; window.selection=f ? await f.text() : 'empty'; });}</script>" +
        "</body></html>";

    @Test public void syntheticSessionPersistsAcrossActivityAndLogoutClearsIt() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Activity first = launch(instrumentation);
        Activity second = null;
        try {
            WebView web = findWebView(first.findViewById(android.R.id.content));
            loadFixture(instrumentation, web);
            waitFor(instrumentation, web, "window.fixtureReady === true");
            assertEquals("true", evaluate(instrumentation, web,
                "(function(){document.cookie='" + COOKIE + "=synthetic; path=/; Secure; SameSite=Lax';" +
                "localStorage.setItem('" + STORAGE + "','synthetic');return document.cookie.includes('" + COOKIE + "=synthetic')})()"));
            instrumentation.runOnMainSync(() -> CookieManager.getInstance().flush());
            instrumentation.runOnMainSync(first::finish);
            instrumentation.waitForIdleSync();
            second = launch(instrumentation);
            web = findWebView(second.findViewById(android.R.id.content));
            loadFixture(instrumentation, web);
            waitFor(instrumentation, web, "window.fixtureReady === true");
            assertEquals("true", evaluate(instrumentation, web, "document.cookie.includes('" + COOKIE + "=synthetic') && localStorage.getItem('" + STORAGE + "')==='synthetic'"));
            evaluate(instrumentation, web, "(function(){document.cookie='" + COOKIE + "=; Max-Age=0; path=/; Secure; SameSite=Lax';localStorage.removeItem('" + STORAGE + "');return true})()");
            assertEquals("true", evaluate(instrumentation, web, "!document.cookie.includes('" + COOKIE + "=') && localStorage.getItem('" + STORAGE + "')===null"));
        } finally {
            if (second != null) {
                WebView web = findWebView(second.findViewById(android.R.id.content));
                if (web != null) evaluate(instrumentation, web, "(function(){document.cookie='" + COOKIE + "=; Max-Age=0; path=/; Secure';localStorage.removeItem('" + STORAGE + "');return true})()");
                Activity finished = second;
                instrumentation.runOnMainSync(finished::finish);
            } else instrumentation.runOnMainSync(first::finish);
        }
    }

    @Test public void syntheticFilePickerPassesChosenContentToWebPage() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Activity activity = launch(instrumentation);
        File selected = File.createTempFile("capture-", ".jpg", activity.getCacheDir());
        Files.write(selected.toPath(), "synthetic photo".getBytes(StandardCharsets.UTF_8));
        Uri uri = new Uri.Builder().scheme("content").authority(activity.getPackageName() + ".capture").appendPath(selected.getName()).build();
        IntentFilter filter = new IntentFilter(Intent.ACTION_GET_CONTENT);
        filter.addCategory(Intent.CATEGORY_OPENABLE);
        filter.addDataType("image/*");
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(filter,
            new Instrumentation.ActivityResult(Activity.RESULT_OK, new Intent().setData(uri)), true);
        try {
            WebView web = findWebView(activity.findViewById(android.R.id.content));
            loadFixture(instrumentation, web);
            waitFor(instrumentation, web, "window.fixtureReady === true");
            JSONArray bounds = new JSONArray(evaluate(instrumentation, web,
                "(function(){let r=document.getElementById('file').getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2,devicePixelRatio]})()"));
            int[] location = new int[2];
            instrumentation.runOnMainSync(() -> web.getLocationOnScreen(location));
            float x = location[0] + (float)(bounds.getDouble(0) * bounds.getDouble(2));
            float y = location[1] + (float)(bounds.getDouble(1) * bounds.getDouble(2));
            long now = SystemClock.uptimeMillis();
            instrumentation.sendPointerSync(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0));
            instrumentation.sendPointerSync(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0));
            waitFor(instrumentation, web, "window.selection === 'synthetic photo'");
            assertTrue("System file picker was not requested", monitor.getHits() > 0);
        } finally {
            instrumentation.removeMonitor(monitor);
            selected.delete();
            instrumentation.runOnMainSync(activity::finish);
        }
    }

    @Test public void syntheticPrintCreatesAndroidPrintJob() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Activity activity = launch(instrumentation);
        PrintManager manager = (PrintManager) activity.getSystemService(Activity.PRINT_SERVICE);
        assertNotNull(manager);
        Set<PrintJobId> before = new HashSet<>();
        for (PrintJob job : manager.getPrintJobs()) before.add(job.getId());
        try {
            WebView web = findWebView(activity.findViewById(android.R.id.content));
            loadFixture(instrumentation, web);
            waitFor(instrumentation, web, "window.fixtureReady === true && Boolean(window.__reperticaBlobState)");
            evaluate(instrumentation, web, "(window.print(), true)");
            long deadline = System.currentTimeMillis() + 15000;
            PrintJob created = null;
            while (System.currentTimeMillis() < deadline && created == null) {
                for (PrintJob job : manager.getPrintJobs()) if (!before.contains(job.getId())) { created = job; break; }
                if (created == null) Thread.sleep(100);
            }
            assertNotNull("Android print job was not created", created);
            created.cancel();
        } finally { instrumentation.runOnMainSync(activity::finish); }
    }

    private static Activity launch(Instrumentation instrumentation) {
        return instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static void loadFixture(Instrumentation instrumentation, WebView web) {
        assertNotNull(web);
        instrumentation.runOnMainSync(() -> {
            web.stopLoading();
            WebViewClient original = web.getWebViewClient();
            web.setWebViewClient(new WebViewClient() {
                @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    if (request.isForMainFrame() && FIXTURE.equals(request.getUrl().toString())) {
                        return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(HTML.getBytes(StandardCharsets.UTF_8)));
                    }
                    return original.shouldInterceptRequest(view, request);
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return original.shouldOverrideUrlLoading(view, request); }
                @Override public void onPageStarted(WebView view, String url, Bitmap icon) { original.onPageStarted(view, url, icon); }
                @Override public void onPageFinished(WebView view, String url) { original.onPageFinished(view, url); }
            });
            web.loadUrl(FIXTURE);
        });
    }

    private static void waitFor(Instrumentation instrumentation, WebView web, String script) throws Exception {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            if ("true".equals(evaluate(instrumentation, web, script))) return;
            Thread.sleep(100);
        }
        fail("Timed out waiting for synthetic WebView condition");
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
