package com.repertica.studio;

import android.app.AlertDialog;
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
import android.webkit.JavascriptInterface;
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
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import org.json.JSONObject;

/** Online client: the service, not the application, owns the user's archive. */
public final class MainActivity extends ComponentActivity {
    private static final String HOME = BuildConfig.STUDIO_ORIGIN + "/";
    private static final int PICK_FILE = 101;
    private static final int SAVE_FILE = 102;
    private WebView web;
    private View errorPanel;
    private ProgressBar progress;
    private ValueCallback<Uri[]> fileCallback;
    private volatile String pendingDownload;
    private Uri pendingCapture;
    private volatile File pendingBlob;
    private volatile boolean blobPickerPending;
    private boolean blobTransferPending;
    private BlobDownloadBridge blobBridge;
    private AlertDialog exitDialog;

    // Kept only in memory across configuration changes, not across process death.
    private static final class PendingSave {
        final String download;
        final File blob;
        PendingSave(String download, File blob) { this.download = download; this.blob = blob; }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        cleanCaptures();
        Object retained = getLastCustomNonConfigurationInstance();
        if (retained instanceof PendingSave) {
            PendingSave save = (PendingSave) retained;
            pendingDownload = save.download;
            pendingBlob = save.blob;
            blobPickerPending = pendingBlob != null;
        }
        cleanOldDownloads();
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
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web != null && web.canGoBack()) {
                    web.goBack();
                } else {
                    confirmExit();
                }
            }
        });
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

        blobBridge = new BlobDownloadBridge();
        web.addJavascriptInterface(blobBridge, "ReperticaDownload");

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
                if (isService(uri) || (!request.isForMainFrame() && isFirstPartyBlob(uri))) return false;
                // Only user-initiated external navigations may leave the application.
                if (request.isForMainFrame() && request.hasGesture()) openExternal(uri);
                return true;
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                blobBridge.invalidate();
                if (isService(Uri.parse(url))) errorPanel.setVisibility(View.GONE);
                else { view.stopLoading(); errorPanel.setVisibility(View.VISIBLE); }
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (isService(Uri.parse(url)) && isService(Uri.parse(view.getUrl() == null ? "" : view.getUrl()))) {
                    installBlobHandler(view);
                }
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
            Uri uri = Uri.parse(url);
            if (!isService(uri)) {
                message("Il download è consentito solo da studio.repertica.com.");
                return;
            }
            if (!blobBridge.reserveHttpDownload(url)) { message("Completa prima il download in corso."); return; }
            String filename = URLUtil.guessFileName(url, contentDisposition, mimeType).replaceAll("[\\\\/\\p{Cntrl}]", "_");
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mimeType == null || mimeType.isEmpty() ? "application/octet-stream" : mimeType)
                .putExtra(Intent.EXTRA_TITLE, filename);
            try { startActivityForResult(intent, SAVE_FILE); }
            catch (ActivityNotFoundException e) { pendingDownload = null; message("Nessuna app disponibile per salvare il file."); }
        });
        if (state == null || web.restoreState(state) == null) web.loadUrl(HOME);
    }

    @Override public Object onRetainCustomNonConfigurationInstance() {
        return new PendingSave(pendingDownload, pendingBlob);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (web != null) web.saveState(state);
    }

    private void installBlobHandler(WebView view) {
        try (InputStream input = getAssets().open("blob-download.js"); ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            for (int count; (count = input.read(chunk)) != -1;) buffer.write(chunk, 0, count);
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            String key = android.util.Base64.encodeToString(random, android.util.Base64.NO_WRAP);
            blobBridge.activate(key);
            String script = buffer.toString("UTF-8").replace("__CAPABILITY__", JSONObject.quote(key))
                .replace("__STUDIO_ORIGIN__", JSONObject.quote(BuildConfig.STUDIO_ORIGIN));
            view.evaluateJavascript(script, null);
        } catch (Exception e) {
            blobBridge.invalidate();
        }
    }

    /** The interface is visible to frames, so every operation requires a random capability
     * delivered only to the top-level first-party page, and is invalidated on navigation. */
    public final class BlobDownloadBridge {
        private final BlobTransfer transfer = new BlobTransfer(getCacheDir());
        private String filename;
        private String mime;
        synchronized void activate(String key) { transfer.activate(key); }
        synchronized void invalidate() { transfer.invalidate(); blobTransferPending = false; }
        synchronized boolean reserveHttpDownload(String url) {
            if (pendingDownload != null || blobPickerPending || blobTransferPending) return false;
            pendingDownload = url;
            return true;
        }

        @JavascriptInterface public synchronized boolean begin(String key, String name, String contentType, long length) {
            if (blobPickerPending || blobTransferPending || pendingDownload != null || !transfer.begin(key, length)) return false;
            blobTransferPending = true;
            filename = safeFilename(name);
            mime = safeMime(contentType);
            return true;
        }
        @JavascriptInterface public synchronized boolean append(String key, String content) {
            return transfer.append(key, content);
        }
        @JavascriptInterface public synchronized boolean finish(String key) {
            File result = transfer.finish(key);
            if (result == null) { blobTransferPending = false; return false; }
            pendingBlob = result;
            blobPickerPending = true;
            blobTransferPending = false;
            String chosenName = filename;
            String chosenMime = mime;
            runOnUiThread(() -> startBlobSave(chosenName, chosenMime));
            return true;
        }
        @JavascriptInterface public synchronized void cancel(String key) {
            if (!transfer.isAuthorized(key)) return;
            transfer.cancel(key);
            blobTransferPending = false;
            runOnUiThread(() -> message("Esportazione non riuscita. Riprova."));
        }
        @JavascriptInterface public synchronized void reportFailure(String key) {
            if (transfer.isAuthorized(key)) runOnUiThread(() -> message("Esportazione non riuscita o file troppo grande."));
        }
        @JavascriptInterface public synchronized void print(String key) {
            if (!transfer.isAuthorized(key)) return;
            runOnUiThread(() -> {
                if (!transfer.isAuthorized(key) || web == null || !isService(Uri.parse(web.getUrl() == null ? "" : web.getUrl()))) return;
                android.print.PrintManager manager = (android.print.PrintManager) getSystemService(PRINT_SERVICE);
                if (manager == null) { message("Stampa non disponibile su questo dispositivo."); return; }
                manager.print("Repertica Studio", web.createPrintDocumentAdapter("Repertica Studio"), new android.print.PrintAttributes.Builder().build());
            });
        }
    }

    private static String safeFilename(String name) {
        if (name == null) return "download";
        String cleaned = name.replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..")) return "download";
        return cleaned.length() > 180 ? cleaned.substring(0, 180) : cleaned;
    }

    private static String safeMime(String mime) {
        return mime != null && mime.length() <= 120 && mime.matches("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")
            ? mime : "application/octet-stream";
    }

    private void startBlobSave(String filename, String mime) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime).putExtra(Intent.EXTRA_TITLE, filename);
        try { startActivityForResult(intent, SAVE_FILE); }
        catch (ActivityNotFoundException e) {
            discardPendingBlob();
            message("Nessuna app disponibile per salvare il file.");
        }
    }

    private void discardPendingBlob() {
        File file = pendingBlob;
        pendingBlob = null;
        blobPickerPending = false;
        if (file != null) file.delete();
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
        Uri expected = Uri.parse(BuildConfig.STUDIO_ORIGIN);
        int port = uri.getPort() == -1 ? 443 : uri.getPort();
        int expectedPort = expected.getPort() == -1 ? 443 : expected.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) && expected.getHost().equalsIgnoreCase(uri.getHost())
            && port == expectedPort && uri.getUserInfo() == null;
    }

    /** A brochure preview may embed a blob created by the Studio origin.
     * This exception is used only for subframes and never for top-level pages. */
    private static boolean isFirstPartyBlob(Uri uri) {
        String value = uri.toString();
        if (!"blob".equalsIgnoreCase(uri.getScheme()) || value.length() <= 5) return false;
        Uri embedded = Uri.parse(value.substring(5));
        return isService(embedded) && embedded.getPath() != null && embedded.getPath().length() > 1;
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
            Uri destination = data == null ? null : data.getData();
            boolean validDestination = isDocumentDestination(destination);
            File blob = pendingBlob;
            if (blob != null) {
                pendingBlob = null;
                blobPickerPending = false;
                if (resultCode == RESULT_OK && validDestination) saveBlob(blob, destination);
                else { blob.delete(); if (resultCode == RESULT_OK) message("Destinazione non valida."); }
                return;
            }
            String url = pendingDownload;
            pendingDownload = null;
            if (resultCode == RESULT_OK && url != null) {
                if (validDestination) download(url, destination);
                else message("Destinazione non valida.");
            }
        }
    }

    private boolean isDocumentDestination(Uri uri) {
        return uri != null && "content".equalsIgnoreCase(uri.getScheme()) && uri.getAuthority() != null
            && !uri.getAuthority().isEmpty() && !(getPackageName() + ".capture").equalsIgnoreCase(uri.getAuthority());
    }

    private void saveBlob(File file, Uri destination) {
        new Thread(() -> {
            try (InputStream input = new java.io.FileInputStream(file); OutputStream output = getContentResolver().openOutputStream(destination, "w")) {
                if (output == null) throw new IllegalStateException("Destination unavailable");
                byte[] buffer = new byte[16384];
                for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
                runOnUiThread(() -> message("File salvato."));
            } catch (Exception e) {
                try { DocumentsContract.deleteDocument(getContentResolver(), destination); } catch (Exception ignored) { }
                runOnUiThread(() -> message("Salvataggio non riuscito. Riprova."));
            } finally { file.delete(); }
        }, "studio-blob-save").start();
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

    private void confirmExit() {
        if (isFinishing() || isDestroyed() || (exitDialog != null && exitDialog.isShowing())) return;
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(R.string.exit_title)
            .setMessage(R.string.exit_message)
            .setNegativeButton(android.R.string.cancel, (ignored, which) -> { })
            .setPositiveButton(R.string.exit_confirm, (ignored, which) -> finish())
            .create();
        exitDialog = dialog;
        dialog.setOnDismissListener(ignored -> { if (exitDialog == dialog) exitDialog = null; });
        dialog.show();
    }

    @Override protected void onDestroy() {
        if (exitDialog != null) { exitDialog.dismiss(); exitDialog = null; }
        if (fileCallback != null) { fileCallback.onReceiveValue(null); fileCallback = null; }
        if (blobBridge != null) blobBridge.invalidate();
        if (web != null) { web.removeJavascriptInterface("ReperticaDownload"); web.stopLoading(); web.destroy(); }
        if (!isChangingConfigurations()) discardPendingBlob();
        cleanCaptures();
        super.onDestroy();
    }
    private void cleanCaptures() {
        File[] captures = getCacheDir().listFiles((dir, name) -> name.startsWith("capture-") && name.endsWith(".jpg"));
        if (captures != null) for (File capture : captures) capture.delete();
    }
    private void cleanOldDownloads() {
        long cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000;
        File[] files = getCacheDir().listFiles((dir, name) -> name.startsWith("studio-download-") && name.endsWith(".tmp"));
        if (files != null) for (File file : files) if (!file.equals(pendingBlob) && file.lastModified() < cutoff) file.delete();
    }
    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
