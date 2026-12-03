package com.repertica.studio;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Local content only; run on an isolated emulator with networking disabled. */
@RunWith(AndroidJUnit4.class)
public class BackGestureNavigationTest {
    @Test public void gestureBackNavigatesWebHistoryThenClosesActivity() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        org.junit.Assume.assumeTrue("Solo emulatore Android", "1".equals(shell(instrumentation, "getprop ro.kernel.qemu").trim()));
        org.junit.Assume.assumeTrue("Emulatore offline richiesto", "enabled".equals(shell(instrumentation, "cmd connectivity airplane-mode").trim())
            && "0".equals(shell(instrumentation, "settings get global wifi_on").trim()));
        String systemUi = shell(instrumentation, "dumpsys activity service com.android.systemui/.SystemUIService");
        int edge = systemUi.indexOf("EdgeBackGestureHandler:");
        String handler = edge < 0 ? "" : systemUi.substring(edge, Math.min(systemUi.length(), edge + 1400));
        org.junit.Assume.assumeTrue("Navigazione gestuale non attiva o non verificabile su questo emulatore",
            handler.contains("mIsEnabled=true") && handler.contains("mIsAttached=true") && handler.contains("mIsGestureHandlingEnabled=true"));
        MainActivity activity = (MainActivity) instrumentation.startActivitySync(
            new Intent(instrumentation.getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            WebView web = findWebView(activity.findViewById(android.R.id.content));
            assertNotNull(web);
            instrumentation.runOnMainSync(() -> {
                web.stopLoading();
                WebViewClient original = web.getWebViewClient();
                web.setWebViewClient(new WebViewClient() {
                    @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                        byte[] body = "<html><body>fixture</body></html>".getBytes(StandardCharsets.UTF_8);
                        return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(body));
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return original.shouldOverrideUrlLoading(view, request); }
                    @Override public void onPageStarted(WebView view, String url, Bitmap icon) { original.onPageStarted(view, url, icon); }
                    @Override public void onPageFinished(WebView view, String url) { original.onPageFinished(view, url); }
                });
                web.loadUrl(BuildConfig.STUDIO_ORIGIN + "/back-test/");
            });
            waitFor(instrumentation, web, "document.body && document.body.textContent === 'fixture'");
            instrumentation.runOnMainSync(() -> web.loadUrl(BuildConfig.STUDIO_ORIGIN + "/back-test/second"));
            waitFor(instrumentation, web, "location.pathname.endsWith('/back-test/second')");
            long historyDeadline = System.currentTimeMillis() + 10000;
            AtomicBoolean canGoBack = new AtomicBoolean(false);
            while (!canGoBack.get() && System.currentTimeMillis() < historyDeadline) {
                instrumentation.runOnMainSync(() -> canGoBack.set(web.canGoBack()));
                if (!canGoBack.get()) Thread.sleep(100);
            }
            assertTrue("WebView did not register synthetic history", canGoBack.get());
            android.util.DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            String swipe = "input swipe 1 " + (metrics.heightPixels / 2) + " " + (metrics.widthPixels * 4 / 10) + " " + (metrics.heightPixels / 2) + " 350";
            try (java.io.InputStream result = new android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation().executeShellCommand(swipe))) { while (result.read() != -1) { } }
            waitFor(instrumentation, web, "location.pathname.endsWith('/back-test/')");
            assertFalse(activity.isFinishing());
            instrumentation.runOnMainSync(web::clearHistory);
            Thread.sleep(1000); // Allow the renderer to apply the history reset.
            metrics = activity.getResources().getDisplayMetrics();
            swipe = "input swipe 1 " + (metrics.heightPixels / 2) + " " + (metrics.widthPixels * 4 / 10) + " " + (metrics.heightPixels / 2) + " 350";
            try (java.io.InputStream result = new android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation().executeShellCommand(swipe))) { while (result.read() != -1) { } }
            AlertDialog dialog = waitForDialog(instrumentation, activity);
            assertFalse("Gesture must not close without confirmation", activity.isFinishing());
            instrumentation.runOnMainSync(() -> dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick());
            long deadline = System.currentTimeMillis() + 10000;
            while (!activity.isFinishing() && System.currentTimeMillis() < deadline) Thread.sleep(50);
            assertTrue("Confirmed exit should finish the activity", activity.isFinishing());
        } finally {
            instrumentation.runOnMainSync(activity::finish);
        }
    }

    private static String shell(Instrumentation instrumentation, String command) throws Exception {
        try (java.io.InputStream input = new android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation().executeShellCommand(command));
             java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096]; int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            return output.toString("UTF-8");
        }
    }
    private static AlertDialog waitForDialog(Instrumentation instrumentation, MainActivity activity) throws Exception {
        java.lang.reflect.Field field = MainActivity.class.getDeclaredField("exitDialog");
        field.setAccessible(true);
        AtomicReference<AlertDialog> result = new AtomicReference<>();
        long deadline = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < deadline) {
            instrumentation.runOnMainSync(() -> {
                try { AlertDialog dialog = (AlertDialog) field.get(activity); result.set(dialog != null && dialog.isShowing() ? dialog : null); }
                catch (IllegalAccessException error) { throw new RuntimeException(error); }
            });
            if (result.get() != null) return result.get();
            Thread.sleep(50);
        }
        throw new AssertionError("Expected exit confirmation");
    }

    private static void waitFor(Instrumentation instrumentation, WebView web, String condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            if ("true".equals(evaluate(instrumentation, web, condition))) return;
            Thread.sleep(100);
        }
        fail("Timed out waiting for local WebView navigation");
    }

    private static String evaluate(Instrumentation instrumentation, WebView web, String expression) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> web.evaluateJavascript(expression, value -> { result.set(value); latch.countDown(); }));
        assertTrue("WebView evaluation timed out", latch.await(10, TimeUnit.SECONDS));
        return result.get();
    }

    private static WebView findWebView(View root) {
        if (root instanceof WebView) return (WebView) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                WebView result = findWebView(group.getChildAt(i));
                if (result != null) return result;
            }
        }
        return null;
    }
}
