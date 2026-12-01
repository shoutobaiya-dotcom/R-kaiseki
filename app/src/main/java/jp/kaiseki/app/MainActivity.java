package jp.kaiseki.app;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentSender;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

public class MainActivity extends Activity {
    private static final int REQ_SCAN = 1001;
    private WebView web;
    private boolean ready = false;
    private final ArrayList<String> pending = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String u) {
                ready = true;
                for (String c : pending) web.evaluateJavascript(c, null);
                pending.clear();
            }
        });
        web.addJavascriptInterface(new Bridge(), "AndroidOCR");
        web.loadUrl("file:///android_asset/index.html");
    }

    private class Bridge {
        @JavascriptInterface
        public void scan() {
            runOnUiThread(MainActivity.this::startScan);
        }
    }

    private void toast(String m) {
        runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show());
    }

    private void js(String code) {
        runOnUiThread(() -> {
            if (ready) web.evaluateJavascript(code, null);
            else pending.add(code);
        });
    }

    private void err(String m) {
        js("window.onOcrError(" + JSONObject.quote(String.valueOf(m)) + ")");
    }

    private void startScan() {
        GmsDocumentScannerOptions o = new GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(1)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build();
        GmsDocumentScanning.getClient(o)
                .getStartScanIntent(this)
                .addOnSuccessListener(sender -> {
                    try {
                        startIntentSenderForResult(sender, REQ_SCAN, null, 0, 0, 0);
                    } catch (IntentSender.SendIntentException e) {
                        err(e.getMessage());
                    }
                })
                .addOnFailureListener(e -> err(e.getMessage()));
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SCAN) return;
        toast("スキャン結果コード: " + res + "（-1が正常）");
        if (res != RESULT_OK || data == null) {
            js("window.onOcrCancel()");
            return;
        }
        GmsDocumentScanningResult r = GmsDocumentScanningResult.fromActivityResultIntent(data);
        if (r == null || r.getPages() == null || r.getPages().isEmpty()) {
            err("画像を取得できませんでした");
            return;
        }
        Uri uri = r.getPages().get(0).getImageUri();
        js("window.onOcrStart()");
        recognize(uri);
    }

    private void recognize(Uri uri) {
        try {
            InputImage img = InputImage.fromFilePath(this, uri);
            TextRecognizer rec = TextRecognition.getClient(
                    new JapaneseTextRecognizerOptions.Builder().build());
            rec.process(img)
                    .addOnSuccessListener(text -> {
                        try {
                            JSONArray arr = new JSONArray();
                            for (Text.TextBlock bl : text.getTextBlocks()) {
                                for (Text.Line ln : bl.getLines()) {
                                    for (Text.Element el : ln.getElements()) {
                                        Rect r = el.getBoundingBox();
                                        if (r == null) continue;
                                        JSONObject o = new JSONObject();
                                        o.put("t", el.getText());
                                        o.put("x0", r.left);
                                        o.put("y0", r.top);
                                        o.put("x1", r.right);
                                        o.put("y1", r.bottom);
                                        arr.put(o);
                                    }
                                }
                            }
                            toast("文字認識が完了: " + arr.length() + "個");
                            js("window.onOcr(" + JSONObject.quote(arr.toString()) + ")");
                        } catch (Exception e) {
                            err(e.getMessage());
                        }
                    })
                    .addOnFailureListener(e -> err(e.getMessage()));
        } catch (Exception e) {
            err(e.getMessage());
        }
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
