package com.repertica.studio;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.ClipData;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.File;

/** Online client: the service, not the application, owns the user's archive. */
public final class MainActivity extends Activity {
    private static final String HOME = "https://studio.repertica.com/";
    private static final String HOST = "studio.repertica.com";
    private static final int PICK_FILE = 101;
    private static final int SAVE_FILE = 102;
    private WebView web;
    private View errorPanel;
    private ProgressBar progress;
    private ValueCallback<Uri[]> fileCallback;
    private String pendingDownload;
    private Uri pendingCapture;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        cleanCaptures();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(250, 249, 246));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));
        errorPanel = buildErrorPanel();
        root.addView(errorPanel, new LinearLayout.LayoutParams(-1, -2));
        web = new WebView(this);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true); // Required for documents selected by the system picker.
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);

        web.setWebViewClient(new WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                // This also rejects main-frame POST navigations, which do not always call shouldOverrideUrlLoading.
                if (request.isForMainFrame() && !isService(request.getUrl())) {
                    return new android.webkit.WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", java.util.Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
                }
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (isService(uri)) return false;
                // Only user-initiated external navigations may leave the application.
                if (request.isForMainFrame() && request.hasGesture()) openExternal(uri);
                return true;
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                if (isService(Uri.parse(url))) errorPanel.setVisibility(View.GONE);
                else { view.stopLoading(); errorPanel.setVisibility(View.VISIBLE); }
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) errorPanel.setVisibility(View.VISIBLE);
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse response) {
                if (request.isForMainFrame() && response.getStatusCode() >= 500) errorPanel.setVisibility(View.VISIBLE);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int value) {
                progress.setProgress(value);
                progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
            }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (!isService(Uri.parse(view.getUrl() == null ? "" : view.getUrl()))) {
                    callback.onReceiveValue(null);
                    return true;
                }
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try {
                    if (params.isCaptureEnabled() && acceptsImages(params.getAcceptTypes())) {
                        File image = File.createTempFile("capture-", ".jpg", getCacheDir());
                        pendingCapture = new Uri.Builder().scheme("content").authority(getPackageName() + ".capture")
                            .appendPath(image.getName()).build();
                        Intent capture = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                            .putExtra(MediaStore.EXTRA_OUTPUT, pendingCapture)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        capture.setClipData(ClipData.newRawUri("photo", pendingCapture));
                        startActivityForResult(capture, PICK_FILE);
                    } else {
                        pendingCapture = null;
                        startActivityForResult(params.createIntent(), PICK_FILE);
                    }
                }
                catch (java.io.IOException e) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    message("Impossibile preparare la fotocamera.");
                }
                catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    pendingCapture = null;
                    callback.onReceiveValue(null);
                    message("Nessuna app disponibile per scegliere un file.");
                }
                return true;
            }
        });
        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            if (pendingDownload != null) { message("Completa prima il download in corso."); return; }
            Uri uri = Uri.parse(url);
            if (!isService(uri)) {
                message("Il download è consentito solo da studio.repertica.com.");
                return;
            }
            pendingDownload = url;
            String filename = URLUtil.guessFileName(url, contentDisposition, mimeType).replaceAll("[\\\\/\\p{Cntrl}]", "_");
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mimeType == null || mimeType.isEmpty() ? "application/octet-stream" : mimeType)
                .putExtra(Intent.EXTRA_TITLE, filename);
            try { startActivityForResult(intent, SAVE_FILE); }
            catch (ActivityNotFoundException e) { pendingDownload = null; message("Nessuna app disponibile per salvare il file."); }
        });
        web.loadUrl(HOME);
    }

    private View buildErrorPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(18));
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView text = new TextView(this);
        text.setText("Impossibile raggiungere Repertica Studio. Controlla la connessione e riprova.");
        text.setTextColor(Color.rgb(52, 65, 55));
        panel.addView(text);
        Button retry = new Button(this);
        retry.setText("Riprova");
        retry.setOnClickListener(v -> { panel.setVisibility(View.GONE); web.reload(); });
        panel.addView(retry);
        panel.setVisibility(View.GONE);
        return panel;
    }

    private static boolean isService(Uri uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) && HOST.equalsIgnoreCase(uri.getHost())
            && (uri.getPort() == -1 || uri.getPort() == 443) && uri.getUserInfo() == null;
    }

    private static boolean acceptsImages(String[] types) {
        if (types == null) return false;
        for (String type : types) if (type != null && (type.startsWith("image/") || type.equals(".jpg") || type.equals(".jpeg") || type.equals(".png"))) return true;
        return false;
    }

    private void openExternal(Uri uri) {
        String scheme = uri.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"mailto".equalsIgnoreCase(scheme) && !"tel".equalsIgnoreCase(scheme)) {
            message("Collegamento non supportato.");
            return;
        }
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (ActivityNotFoundException e) { message("Nessuna app disponibile per aprire il collegamento."); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_FILE && fileCallback != null) {
            ValueCallback<Uri[]> callback = fileCallback;
            fileCallback = null;
            Uri[] result = pendingCapture != null && resultCode == RESULT_OK
                ? new Uri[] { pendingCapture } : WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            pendingCapture = null;
            if (result != null) for (Uri uri : result) {
                if (uri == null || !"content".equalsIgnoreCase(uri.getScheme())) { result = null; break; }
            }
            callback.onReceiveValue(result);
        } else if (requestCode == SAVE_FILE) {
            String url = pendingDownload;
            pendingDownload = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null && url != null) {
                download(url, data.getData());
            }
        }
    }

    private void download(String address, Uri destination) {
        // Never forward authenticated cookies to another origin: redirects are rejected.
        String cookie = CookieManager.getInstance().getCookie(address);
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                if (!isService(Uri.parse(address))) throw new IllegalArgumentException();
                connection = (HttpURLConnection) new URL(address).openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                if (cookie != null) connection.setRequestProperty("Cookie", cookie);
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) throw new IllegalStateException("HTTP " + status);
                try (InputStream input = connection.getInputStream(); OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
                    if (output == null) throw new IllegalStateException("Destination unavailable");
                    byte[] buffer = new byte[16384];
                    for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
                }
                runOnUiThread(() -> message("File salvato."));
            } catch (Exception e) {
                try { DocumentsContract.deleteDocument(getContentResolver(), destination); } catch (Exception ignored) { }
                runOnUiThread(() -> message("Download non riuscito. Riprova dalla pagina."));
            } finally { if (connection != null) connection.disconnect(); }
        }, "studio-download").start();
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (fileCallback != null) { fileCallback.onReceiveValue(null); fileCallback = null; }
        if (web != null) { web.stopLoading(); web.destroy(); }
        cleanCaptures();
        super.onDestroy();
    }
    private void cleanCaptures() {
        File[] captures = getCacheDir().listFiles((dir, name) -> name.startsWith("capture-") && name.endsWith(".jpg"));
        if (captures != null) for (File capture : captures) capture.delete();
    }
    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
