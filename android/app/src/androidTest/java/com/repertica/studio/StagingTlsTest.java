package com.repertica.studio;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.http.SslError;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.SslErrorHandler;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLHandshakeException;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Run only with an operator-created CA and a local synthetic HTTPS server. */
@RunWith(AndroidJUnit4.class)
public class StagingTlsTest {
    @Test public void acceptsOnlyConfiguredCaAndReportsWebLocks() throws Exception {
        assumeTrue(BuildConfig.STUDIO_STAGING);
        String mode = InstrumentationRegistry.getArguments().getString("tls_mode", "trusted");
        assertTrue("Expected trusted or untrusted test mode", mode.equals("trusted") || mode.equals("untrusted"));
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Activity activity = instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        CountDownLatch sslError = new CountDownLatch(1);
        try {
            WebView web = findWebView(activity.findViewById(android.R.id.content));
            assertNotNull(web);
            instrumentation.runOnMainSync(() -> {
                WebViewClient original = web.getWebViewClient();
                web.stopLoading(); web.clearSslPreferences();
                web.setWebViewClient(new WebViewClient() {
                    @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                        if (error.getUrl() != null && error.getUrl().contains("synthetic=tls-check")) sslError.countDown();
                        original.onReceivedSslError(view, handler, error);
                    }
                    @Override public void onPageFinished(WebView view, String url) { original.onPageFinished(view, url); }
                });
                web.loadUrl(BuildConfig.STUDIO_ORIGIN + "/?synthetic=tls-check");
            });
            if (mode.equals("untrusted")) {
                assertTrue("An untrusted certificate must be rejected", sslError.await(20, TimeUnit.SECONDS));
                return;
            }
            long deadline = System.currentTimeMillis() + 20000;
            boolean ready = false;
            while (System.currentTimeMillis() < deadline) {
                if ("true".equals(evaluate(instrumentation, web, "window.fixtureReady === true"))) { ready = true; break; }
                if (sslError.getCount() == 0) fail("The operator-supplied CA was rejected");
                Thread.sleep(100);
            }
            assertTrue("Synthetic HTTPS fixture did not load", ready);
            assertEquals("A secure context is required", "true", evaluate(instrumentation, web, "window.isSecureContext === true"));
            assertEquals("Web Locks are unavailable in this WebView", "true", evaluate(instrumentation, web, "typeof navigator.locks?.request === 'function'"));
            evaluate(instrumentation, web, "(window.lockProbe=false,navigator.locks.request('synthetic-check',()=>{window.lockProbe=true}),true)");
            deadline = System.currentTimeMillis() + 10000;
            while (System.currentTimeMillis() < deadline && !"true".equals(evaluate(instrumentation, web, "window.lockProbe === true"))) Thread.sleep(100);
            assertEquals("Web Lock could not be acquired", "true", evaluate(instrumentation, web, "window.lockProbe === true"));
            // Fixture certificate also has DNS:localhost, so this must fail on
            // CA trust, not hostname matching. Only the exact IP is trusted.
            HttpsURLConnection otherHost = (HttpsURLConnection) new URL("https://localhost:14100/").openConnection();
            otherHost.setConnectTimeout(5000); otherHost.setReadTimeout(5000);
            try { otherHost.getInputStream().close(); fail("Staging CA must not be trusted for localhost"); }
            catch (SSLHandshakeException expected) { /* CA is not trusted for another host. */ }
            finally { otherHost.disconnect(); }
        } finally { instrumentation.runOnMainSync(activity::finish); }
    }

    private static String evaluate(Instrumentation instrumentation, WebView web, String script) throws Exception {
        CountDownLatch latch = new CountDownLatch(1); AtomicReference<String> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> web.evaluateJavascript(script, value -> { result.set(value); latch.countDown(); }));
        assertTrue("JavaScript evaluation timed out", latch.await(10, TimeUnit.SECONDS)); return result.get();
    }
    private static WebView findWebView(View root) {
        if (root instanceof WebView) return (WebView) root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            WebView result = findWebView(((ViewGroup) root).getChildAt(i)); if (result != null) return result;
        }
        return null;
    }
}
