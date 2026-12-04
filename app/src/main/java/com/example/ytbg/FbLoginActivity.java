package com.example.ytbg;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * تسجيل الدخول إلى فيسبوك داخل التطبيق ليتمكن المشغّل من تشغيل الفيديوهات الخاصة
 * وتجاوز جدار تسجيل الدخول. التطبيق لا يقرأ كلمة المرور؛ تُحفظ جلسة الدخول (كوكيز) على الجهاز فقط.
 * التنقل مقيّد بنطاقات فيسبوك.
 */
public class FbLoginActivity extends Activity {
    private static final String[] FB_URLS = {
            "https://www.facebook.com", "https://m.facebook.com", "https://web.facebook.com",
            "https://facebook.com", "https://mbasic.facebook.com"};
    private static final String[] ALLOWED = {"facebook.com", "fbcdn.net", "facebook.net", "fbsbx.com", "fb.com"};

    private WebView web;

    /** أصل المتصفح بدون علامات WebView التي يرفضها فيسبوك. */
    static String chromeUa(Context c) {
        try {
            return WebSettings.getDefaultUserAgent(c).replace("; wv", "").replaceAll("Version/\\d+\\.\\d+ ", "");
        } catch (Exception e) {
            return null;
        }
    }

    static boolean loggedIn() {
        try {
            for (String u : FB_URLS) {
                String ck = CookieManager.getInstance().getCookie(u);
                if (ck != null && ck.contains("c_user=")) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** يمسح كوكيز فيسبوك فقط دون المساس بجلسة يوتيوب. */
    static void clearFb() {
        CookieManager cm = CookieManager.getInstance();
        for (String u : FB_URLS) {
            String ck = cm.getCookie(u);
            if (ck == null) continue;
            for (String part : ck.split(";")) {
                int eq = part.indexOf('=');
                if (eq <= 0) continue;
                String name = part.substring(0, eq).trim();
                cm.setCookie(u, name + "=; Max-Age=0; Path=/; Domain=.facebook.com");
                cm.setCookie(u, name + "=; Max-Age=0; Path=/");
            }
        }
        cm.flush();
        try {
            WebStorage ws = WebStorage.getInstance();
            for (String u : FB_URLS) ws.deleteOrigin(u);
        } catch (Exception ignored) { }
    }

    private static boolean allowed(Uri u) {
        if (u == null || !"https".equalsIgnoreCase(u.getScheme())) return false;
        String h = u.getHost();
        if (h == null) return false;
        h = h.toLowerCase(Locale.US);
        for (String s : ALLOWED) {
            if (h.equals(s) || h.endsWith("." + s)) return true;
        }
        return false;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xFFE8EBF0);
        bar.setPadding((int) (8 * d), (int) (6 * d), (int) (8 * d), (int) (6 * d));
        TextView t = new TextView(this);
        t.setText("تسجيل الدخول إلى فيسبوك");
        t.setTextColor(Color.BLACK);
        t.setTextSize(15);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button done = new Button(this);
        done.setText("تم");
        done.setOnClickListener(v -> {
            CookieManager.getInstance().flush();
            Toast.makeText(this, loggedIn() ? "تم حفظ الدخول" : "لم يتم تسجيل الدخول بعد", Toast.LENGTH_SHORT).show();
            finish();
        });
        bar.addView(done);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        String ua = chromeUa(this);
        if (ua != null) s.setUserAgentString(ua);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !allowed(r.getUrl());
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                CookieManager.getInstance().flush();
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        web.loadUrl("https://m.facebook.com/login/");
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
