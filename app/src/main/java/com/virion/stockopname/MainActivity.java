package com.virion.stockopname;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.util.Base64;
import android.view.View;
import android.webkit.*;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private WebView w;
    private ValueCallback<Uri[]> f;
    private static final int C = 1001;
    private static final int SAVE_FILE_REQUEST = 1002;
    private boolean doubleBackToExitPressedOnce = false;
    private File pendingSaveFile;
    private SharedPreferences sessionPrefs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        sessionPrefs = getSharedPreferences("virion_so_session", MODE_PRIVATE);

        w = findViewById(R.id.webView);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setDatabaseEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        w.addJavascriptInterface(new AndroidExportBridge(), "AndroidInterface");

        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleExternalUrl(request.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleExternalUrl(url);
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String o, GeolocationPermissions.Callback c) {
                c.invoke(o, true, false);
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> request.grant(request.getResources()));
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> c, FileChooserParams q) {
                f = c;
                try {
                    startActivityForResult(q.createIntent(), C);
                    return true;
                } catch (Exception e) {
                    f = null;
                    return false;
                }
            }
        });

        if (android.os.Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{
                Manifest.permission.CAMERA,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            }, 10);
        }

        w.loadUrl("https://virionbookstore.github.io/StockOpname/");
    }

    private boolean handleExternalUrl(String url) {
        if (url == null) return false;
        if (url.startsWith("intent://")) {
            try {
                Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                if (intent != null) {
                    startActivity(intent);
                    return true;
                }
            } catch (Exception e) {
                Toast.makeText(this, "Aplikasi tujuan tidak ditemukan", Toast.LENGTH_SHORT).show();
                return true;
            }
        } else if (url.startsWith("whatsapp://") || url.contains("api.whatsapp.com") || url.contains("wa.me")) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                startActivity(intent);
                return true;
            } catch (Exception e) {
                Toast.makeText(this, "WhatsApp tidak terpasang di HP ini", Toast.LENGTH_SHORT).show();
                return true;
            }
        }
        return false;
    }

    private File writeTempExcel(String fileName, String base64Data) throws IOException {
        String safeName = sanitizeFileName(fileName);
        if (!safeName.toLowerCase().endsWith(".xlsx")) safeName += ".xlsx";
        File dir = new File(getCacheDir(), "shared");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Folder cache tidak dapat dibuat");
        File file = new File(dir, safeName);
        byte[] bytes = Base64.decode(base64Data, Base64.DEFAULT);
        FileOutputStream out = new FileOutputStream(file);
        out.write(bytes);
        out.close();
        return file;
    }

    private class AndroidExportBridge {
        @JavascriptInterface
        public void saveSession(String nama, String role) {
            sessionPrefs.edit()
                .putString("nama", nama == null ? "" : nama)
                .putString("role", role == null ? "" : role)
                .apply();
        }

        @JavascriptInterface
        public String getSession() {
            String nama = sessionPrefs.getString("nama", "");
            String role = sessionPrefs.getString("role", "");
            if (nama.isEmpty() || role.isEmpty()) return "";
            return Base64.encodeToString((nama + "\n" + role).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        }

        @JavascriptInterface
        public void clearSession() {
            sessionPrefs.edit().clear().apply();
        }

        @JavascriptInterface
        public void saveExcel(final String fileName, final String base64Data) {
            runOnUiThread(() -> {
                try {
                    File file = writeTempExcel(fileName, base64Data);
                    pendingSaveFile = file;
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                    intent.putExtra(Intent.EXTRA_TITLE, file.getName());
                    startActivityForResult(intent, SAVE_FILE_REQUEST);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal menyimpan Excel: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void shareExcel(final String fileName, final String base64Data, final String summaryText) {
            runOnUiThread(() -> {
                try {
                    File file = writeTempExcel(fileName, base64Data);
                    shareFileWithText(file, summaryText);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal membagikan Excel: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void exportExcel(final String fileName, final String base64Data) {
            runOnUiThread(() -> {
                try {
                    File file = writeTempExcel(fileName, base64Data);
                    showExportOptions(file);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal menyiapkan Excel: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private String sanitizeFileName(String name) {
        if (name == null || name.trim().isEmpty()) return "Laporan_StockOpname.xlsx";
        return name.replaceAll("[^A-Za-z0-9._ -]", "_");
    }

    private void showExportOptions(final File file) {
        new AlertDialog.Builder(this)
            .setTitle("File Excel siap")
            .setItems(new String[]{"Bagikan ke aplikasi lain", "Simpan file di HP"}, (dialog, which) -> {
                if (which == 0) shareFileWithText(file, "");
                else {
                    pendingSaveFile = file;
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                    intent.putExtra(Intent.EXTRA_TITLE, file.getName());
                    startActivityForResult(intent, SAVE_FILE_REQUEST);
                }
            }).show();
    }

    private void shareFileWithText(File file, String text) {
        Uri uri = Uri.parse("content://" + getPackageName() + ".sharedfiles/" + Uri.encode(file.getName()));
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        share.putExtra(Intent.EXTRA_STREAM, uri);
        if (text != null && !text.trim().isEmpty()) {
            share.putExtra(Intent.EXTRA_TEXT, text);
        }
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        share.setClipData(ClipData.newRawUri("Excel", uri));
        startActivity(Intent.createChooser(share, "Bagikan file Excel (.xlsx)"));
    }

    private void saveFileToUri(Uri uri) {
        File source = pendingSaveFile;
        pendingSaveFile = null;
        if (uri == null || source == null) return;
        try {
            java.io.OutputStream output = getContentResolver().openOutputStream(uri);
            if (output == null) throw new IOException("Tidak dapat membuka lokasi penyimpanan");
            java.io.InputStream input = new java.io.FileInputStream(source);
            byte[] buffer = new byte[8192];
            int len;
            while ((len = input.read(buffer)) != -1) output.write(buffer, 0, len);
            input.close();
            output.close();
            Toast.makeText(this, "File Excel berhasil disimpan!", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Gagal menyimpan file: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int r, int c, Intent d) {
        super.onActivityResult(r, c, d);
        if (r == C && f != null) {
            f.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(c, d));
            f = null;
        } else if (r == SAVE_FILE_REQUEST) {
            saveFileToUri(d == null ? null : d.getData());
        }
    }

    @Override
    public void onBackPressed() {
        if (w.canGoBack()) w.goBack();
        else {
            if (doubleBackToExitPressedOnce) { super.onBackPressed(); return; }
            doubleBackToExitPressedOnce = true;
            Toast.makeText(this, "Tekan sekali lagi untuk keluar aplikasi", Toast.LENGTH_SHORT).show();
            new Handler().postDelayed(() -> doubleBackToExitPressedOnce = false, 2000);
        }
    }
}
