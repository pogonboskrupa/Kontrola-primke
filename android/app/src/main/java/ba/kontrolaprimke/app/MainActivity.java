package ba.kontrolaprimke.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Omotač oko web aplikacije (index.html u assets). Aplikacija radi potpuno offline;
 * ova klasa dodaje ono što WebView sam ne zna: izbor fotografija/kamera, snimanje
 * fajlova u Preuzimanja, štampu, dijeljenje i dugme Nazad.
 */
public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/index.html";
    private static final int REQ_FILE = 1;

    private WebView web;
    private ValueCallback<Uri[]> filePathCallback;
    private Uri cameraUri;
    private boolean printing = false;

    private static class OtvoreniFajl {
        Uri uri; OutputStream out; String ime; String mime;
    }
    private final Map<String, OtvoreniFajl> otvoreni = new HashMap<>();

    private static final String INJECT_JS =
        "(function(){if(window.__kpInjected)return;window.__kpInjected=true;" +
        "window.print=function(){window.dispatchEvent(new Event('beforeprint'));AndroidBridge.print();};" +
        "Object.defineProperty(navigator,'share',{configurable:true,value:function(d){" +
        "AndroidBridge.share((d&&d.title)||'',(d&&d.text)||'');return Promise.resolve();}});" +
        "})();";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // localStorage + IndexedDB (podaci kontrola)
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setTextZoom(100);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, false);   // aplikacija ima svoj tamni režim
        }

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
            .addPathHandler("/", new WebViewAssetLoader.AssetsPathHandler(this))
            .build();

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (!HOST.equals(uri.getHost())) return null;
                // Service worker se ne koristi u APK-u (resursi su već u paketu; SW bi samo držao stare verzije)
                WebResourceResponse r = "/sw.js".equals(uri.getPath()) ? null : loader.shouldInterceptRequest(uri);
                if (r != null) return r;
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                    new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (HOST.equals(uri.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
                return true;
            }

            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap f) {
                v.evaluateJavascript(INJECT_JS, null);
            }
            @Override public void onPageFinished(WebView v, String url) {
                v.evaluateJavascript(INJECT_JS, null);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                cameraUri = null;

                boolean slike = false;
                for (String t : params.getAcceptTypes()) if (t != null && t.startsWith("image")) slike = true;

                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType(slike ? "image/*" : "*/*");
                if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }

                Intent chooser = Intent.createChooser(pick, slike ? "Fotografija" : "Odaberi fajl");
                if (slike) {
                    try {
                        File dir = new File(getCacheDir(), "photos");
                        dir.mkdirs();
                        String ime = "IMG_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
                        File f = new File(dir, ime);
                        cameraUri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", f);
                        Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                        cam.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
                        cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
                    } catch (Exception e) { cameraUri = null; }
                }
                try {
                    startActivityForResult(chooser, REQ_FILE);
                } catch (Exception e) {
                    filePathCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
                return true;
            }
        });

        web.loadUrl(START_URL);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILE || filePathCallback == null) return;
        Uri[] rezultat = null;
        if (resultCode == RESULT_OK) {
            ClipData clip = data != null ? data.getClipData() : null;
            if (clip != null && clip.getItemCount() > 0) {
                rezultat = new Uri[clip.getItemCount()];
                for (int i = 0; i < rezultat.length; i++) rezultat[i] = clip.getItemAt(i).getUri();
            } else if (data != null && data.getData() != null) {
                rezultat = new Uri[]{data.getData()};
            } else if (cameraUri != null) {
                rezultat = new Uri[]{cameraUri};
            }
        }
        filePathCallback.onReceiveValue(rezultat);
        filePathCallback = null;
        cameraUri = null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        if (printing) {                    // aplikacija vraća proširene kartice nakon štampe
            printing = false;
            web.evaluateJavascript("window.dispatchEvent(new Event('afterprint'))", null);
        }
    }

    @Override
    protected void onPause() {
        // snimi sve i osvježi automatsku kopiju prije nego sistem može ugasiti aplikaciju
        web.evaluateJavascript("window.kpPauza&&window.kpPauza()", null);
        web.onPause();
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript(
            "(function(){try{return window.androidBack?window.androidBack():false}catch(e){return false}})()",
            value -> { if (!"true".equals(value)) MainActivity.super.onBackPressed(); });
    }

    /** Metode koje web aplikacija zove preko window.AndroidBridge. */
    private class Bridge {

        @JavascriptInterface
        public String beginFile(String ime, String mime) {
            try {
                ime = ime.replaceAll("[\\\\/:*?\"<>|]", "_");
                mime = mime.split(";")[0].trim();
                ContentResolver cr = getContentResolver();
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, ime);
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                v.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new IOException("MediaStore insert");
                OtvoreniFajl f = new OtvoreniFajl();
                f.uri = uri; f.out = cr.openOutputStream(uri); f.ime = ime; f.mime = mime;
                String id = java.util.UUID.randomUUID().toString();
                synchronized (otvoreni) { otvoreni.put(id, f); }
                return id;
            } catch (Exception e) {
                toast("Fajl nije sačuvan: " + e.getMessage());
                return "";
            }
        }

        @JavascriptInterface
        public void appendChunk(String id, String base64) {
            OtvoreniFajl f; synchronized (otvoreni) { f = otvoreni.get(id); }
            if (f == null) return;
            try { f.out.write(Base64.decode(base64, Base64.DEFAULT)); }
            catch (Exception e) { toast("Greška pri snimanju: " + e.getMessage()); }
        }

        @JavascriptInterface
        public void endFile(String id) {
            OtvoreniFajl f; synchronized (otvoreni) { f = otvoreni.remove(id); }
            if (f == null) return;
            try {
                f.out.close();
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(f.uri, v, null, null);
                toast("Sačuvano u Preuzimanja: " + f.ime);
                // PDF i Word se odmah otvore u aplikaciji za pregled (iz nje se mogu i podijeliti)
                if (f.mime.equals("application/pdf") || f.mime.contains("wordprocessingml")) {
                    final Intent i = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(f.uri, f.mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    runOnUiThread(() -> { try { startActivity(i); } catch (Exception ignored) {} });
                }
            } catch (Exception e) {
                toast("Greška pri snimanju: " + e.getMessage());
            }
        }

        /** Upiše (prepiše) fajl u Preuzimanja/KontrolaPrimke; ostaje i nakon brisanja aplikacije. */
        @JavascriptInterface
        public synchronized boolean autoKopija(String ime, String sadrzaj) {
            try {
                ime = ime.replaceAll("[^A-Za-z0-9._-]", "_");
                byte[] bajti = sadrzaj.getBytes(StandardCharsets.UTF_8);
                ContentResolver cr = getContentResolver();
                SharedPreferences sp = getSharedPreferences("auto_kopije", MODE_PRIVATE);
                String stari = sp.getString(ime, null);
                if (stari != null) {
                    try { zapisi(cr, Uri.parse(stari), bajti); return true; }
                    catch (Exception obrisan) { /* korisnik obrisao fajl - napravi novi */ }
                }
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, ime);
                v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/KontrolaPrimke");
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                zapisi(cr, uri, bajti);
                sp.edit().putString(ime, uri.toString()).apply();
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        private void zapisi(ContentResolver cr, Uri uri, byte[] bajti) throws IOException {
            try (OutputStream out = cr.openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException("nema pristupa");
                out.write(bajti);
            }
        }

        @JavascriptInterface
        public void print() {
            runOnUiThread(() -> {
                PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                String ime = "Kontrola primke";
                printing = true;
                pm.print(ime, web.createPrintDocumentAdapter(ime), new PrintAttributes.Builder().build());
            });
        }

        @JavascriptInterface
        public void share(String naslov, String tekst) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_SUBJECT, naslov);
                i.putExtra(Intent.EXTRA_TEXT, tekst);
                startActivity(Intent.createChooser(i, naslov.isEmpty() ? "Podijeli" : naslov));
            });
        }
    }

    private void toast(String poruka) {
        runOnUiThread(() -> Toast.makeText(this, poruka, Toast.LENGTH_LONG).show());
    }
}
