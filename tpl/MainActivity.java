package com.sitewrap.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    // ---- Build options (filled in by build.sh) ----
    static final String APP_NAME = "@APPNAME@";
    static final String START_URL = "@URL@";
    static final boolean CURSOR_DEFAULT = @CURSOR@;   // start in mouse-cursor mode
    static final boolean BROWSER = @URLBAR@;          // address bar, bookmarks, D-pad focus helpers
    static final String UA = "@UA@";
    static final int DEFAULT_ZOOM = @ZOOM@;           // text size in percent
    static final boolean LOCK_TO_SITE = @LOCK@;       // block links to other websites
    static final boolean ADBLOCK = @ADBLOCK@;         // block common ad / tracker hosts
    static final String UPDATE_REPO = "@UPDATE_REPO@"; // owner/repo with an app-<slug> release, or ""
    static final String UPDATE_TAG = "@UPDATE_TAG@";
    static final int VERSION_CODE = @VERSIONCODE@;
    static final int ACCENT = @ACCENT@;

    static final int BG = 0xFF0B0D12, PANEL = 0xF0151922, CARD = 0xFF1C212C, TEXT = 0xFFF2F4F8, DIM = 0xFF9AA3B2;

    static final String[] AD_HOSTS = {
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "pagead2.googlesyndication.com", "googletagservices.com", "google-analytics.com", "googletagmanager.com",
        "adnxs.com", "adsrvr.org", "advertising.com", "amazon-adsystem.com", "criteo.com", "criteo.net",
        "taboola.com", "outbrain.com", "rubiconproject.com", "pubmatic.com", "openx.net", "casalemedia.com",
        "smartadserver.com", "scorecardresearch.com", "quantserve.com", "moatads.com", "adform.net",
        "yieldmo.com", "sharethrough.com", "media.net", "zedo.com", "revcontent.com", "mgid.com",
        "popads.net", "popcash.net", "propellerads.com", "adcolony.com", "unityads.unity3d.com",
        "hotjar.com", "mixpanel.com", "facebook.net", "connect.facebook.net", "ads-twitter.com",
        "analytics.twitter.com", "bat.bing.com", "ads.yahoo.com", "adsafeprotected.com", "serving-sys.com",
        "teads.tv", "spotxchange.com", "springserve.com", "imasdk.googleapis.com"
    };
    static final Set<String> AD_SET = new HashSet<String>(Arrays.asList(AD_HOSTS));

    // ---- Page scripts ----
    // Picks the playing <video> (or the first one) as `v`, runs the code, returns its result or 'none'.
    static String onVideo(String js) {
        return "(function(){var a=document.querySelectorAll('video'),v=null;for(var i=0;i<a.length;i++){if(!a[i].paused){v=a[i];break;}}if(!v)v=a[0];if(!v)return 'none';try{" + js + "}catch(e){}return 'ok';})()";
    }
    static final String PLAYING_JS = "(function(){var a=document.querySelectorAll('video');for(var i=0;i<a.length;i++){if(!a[i].paused&&!a[i].ended)return true;}return false;})()";
    static final String PAUSE_ALL_JS = "(function(){var a=document.querySelectorAll('video,audio');for(var i=0;i<a.length;i++)try{a[i].pause();}catch(e){}})()";
    // Navigation, focus outline, picture-in-picture blocker and Back handling for pages: see tpl/page.js.
    static final String PAGE_JS = "@PAGEJS@";
    static String pageCall(String call) { return PAGE_JS + ";window.__sw." + call; }

    // ---- State ----
    final Handler hnd = new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    FrameLayout root;
    WebView web;
    PointerView pointer;
    LoadBar loadBar;
    View splash, errorView, panelScrim;
    LinearLayout panel;
    TextView hud, errorTitle, errorMsg;
    FsClient fsClient;
    boolean cursorMode = CURSOR_DEFAULT, inFs = false, menuLong = false, panelOpen = false;
    boolean firstLoadDone = false, mainFrameFailed = false, adblockOn = ADBLOCK, keepAwake = false;
    float cx, cy;
    long lastBackAt = 0, navSentAt = 0;
    boolean navBusy = false;
    int zoom = DEFAULT_ZOOM, sleepMinutes = 0;
    long sleepAt = 0;
    String baseHost;
    BroadcastReceiver netReceiver;

    final Runnable hideHud = new Runnable() { public void run() {
        hud.animate().alpha(0f).translationY(dp(12)).setDuration(220).start();
    }};
    final Runnable videoPoll = new Runnable() { public void run() {
        web.evaluateJavascript(pageCall("noPip()"), null);
        web.evaluateJavascript(PLAYING_JS, new ValueCallback<String>() {
            public void onReceiveValue(String r) { setKeepAwake(inFs || "true".equals(r)); }
        });
        hnd.postDelayed(this, 3000);
    }};
    final Runnable focusPoll = new Runnable() { public void run() {
        web.evaluateJavascript(pageCall("sweep()"), null);
        hnd.postDelayed(this, 2500);
    }};
    // The page counts as ready once it has drawn real content (many sites build it with JavaScript
    // after the page itself has loaded, leaving a blank screen in between).
    static final String READY_JS = "(function(){var b=document.body;if(!b||document.readyState==='loading')return false;"
        + "var n=0,els=b.querySelectorAll('img,video,canvas,svg,a,button,h1,h2,h3,h4,p,li,input');"
        + "for(var i=0;i<els.length&&n<6;i++){var r=els[i].getBoundingClientRect();if(r.width>12&&r.height>12&&r.bottom>0&&r.top<innerHeight&&r.right>0&&r.left<innerWidth)n++;}"
        + "return n>=6||(b.innerText||'').trim().length>300;})()";
    final Runnable readyPoll = new Runnable() { public void run() {
        if (splash == null || splash.getVisibility() != View.VISIBLE) return;
        web.evaluateJavascript(READY_JS, new ValueCallback<String>() {
            public void onReceiveValue(String r) {
                if ("true".equals(r)) hnd.postDelayed(new Runnable() { public void run() { hideSplash(); } }, 300);
                else hnd.postDelayed(readyPoll, 300);
            }
        });
    }};
    final Runnable sleepRun = new Runnable() { public void run() {
        web.evaluateJavascript(PAUSE_ALL_JS, null);
        showHud("Sleep timer: goodbye");
        hnd.postDelayed(new Runnable() { public void run() { finish(); } }, 2500);
    }};

    // ================================================================ lifecycle

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("sw", MODE_PRIVATE);
        zoom = prefs.getInt("zoom", DEFAULT_ZOOM);
        adblockOn = ADBLOCK && prefs.getBoolean("adblock", true);
        baseHost = hostOf(START_URL);
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(UA);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setTextZoom(zoom);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new Client());
        fsClient = new FsClient();
        web.setWebChromeClient(fsClient);
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        root.addView(web, match());

        pointer = new PointerView(this);
        root.addView(pointer, match());
        loadBar = new LoadBar(this);
        root.addView(loadBar, new FrameLayout.LayoutParams(-1, dp(4), Gravity.TOP));
        buildError();
        buildPanel();
        buildHud();
        buildSplash();
        if (b == null && prefs.getBoolean("introSound", true)) playIntroSound();
        setContentView(root);
        web.requestFocus();
        root.post(new Runnable() { public void run() {
            cx = root.getWidth() / 2f; cy = root.getHeight() / 2f; pointer.invalidate();
        }});

        // Reopen the last page, unless the app was rebuilt for a different start address.
        String start = START_URL;
        if (START_URL.equals(prefs.getString("start", null))) {
            String last = prefs.getString("last", null);
            if (last != null && allowed(last)) start = last;
        }
        prefs.edit().putString("start", START_URL).apply();
        web.loadUrl(start);

        // Hide the splash after the first page, or after 12 s at most.
        hnd.postDelayed(new Runnable() { public void run() { hideSplash(); } }, 20000);   // never longer than 20 s
        if (!UPDATE_REPO.isEmpty() && System.currentTimeMillis() - prefs.getLong("updChecked", 0) > 12 * 3600 * 1000L)
            hnd.postDelayed(new Runnable() { public void run() { checkUpdate(false); } }, 8000);
    }

    @Override protected void onPause() {
        super.onPause();
        hnd.removeCallbacks(videoPoll);
        hnd.removeCallbacks(focusPoll);
        stopIntroSound();
        String u = web.getUrl();
        if (u != null && (u.startsWith("http://") || u.startsWith("https://")) && !mainFrameFailed)
            prefs.edit().putString("last", u).apply();
        CookieManager.getInstance().flush();
        web.onPause();
        if (netReceiver != null) { try { unregisterReceiver(netReceiver); } catch (Exception e) { } netReceiver = null; }
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        hnd.removeCallbacks(videoPoll);
        hnd.postDelayed(videoPoll, 2000);
        if (BROWSER) { hnd.removeCallbacks(focusPoll); hnd.postDelayed(focusPoll, 2000); }
        // Retry automatically when the network comes back.
        netReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (errorView.getVisibility() == View.VISIBLE && online()) retry();
            }
        };
        registerReceiver(netReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
    }

    @Override protected void onDestroy() {
        hnd.removeCallbacksAndMessages(null);
        if (fsClient != null) fsClient.onHideCustomView();
        root.removeView(web);
        web.destroy();
        super.onDestroy();
    }

    // ================================================================ UI building

    int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    static FrameLayout.LayoutParams match() { return new FrameLayout.LayoutParams(-1, -1); }
    static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif" + (bold ? "-medium" : ""), Typeface.NORMAL));
        return t;
    }

    // A focusable button that lights up in the accent colour when selected with the remote.
    TextView button(String label, final Runnable action) {
        final TextView t = text(label, 18, TEXT, true);
        t.setPadding(dp(20), dp(13), dp(20), dp(13));
        t.setFocusable(true);
        t.setClickable(true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        StateListDrawable sl = new StateListDrawable();
        GradientDrawable on = rounded(ACCENT, 12);
        sl.addState(new int[]{android.R.attr.state_focused}, on);
        sl.addState(new int[]{android.R.attr.state_pressed}, on);
        sl.addState(new int[]{}, rounded(0x14FFFFFF, 12));
        t.setBackground(sl);
        t.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean f) {
                v.animate().scaleX(f ? 1.04f : 1f).scaleY(f ? 1.04f : 1f).setDuration(120).start();
                ((TextView) v).setTextColor(f ? contrastOn(ACCENT) : TEXT);
            }
        });
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { action.run(); } });
        return t;
    }

    static int contrastOn(int c) {
        double l = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c);
        return l > 170 ? 0xFF101318 : Color.WHITE;
    }

    static final long INTRO_MS = 3200;   // the intro plays at least this long
    long splashAt;

    void buildSplash() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xFF02040A);
        f.addView(new Aurora(this), match());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(getResources().getIdentifier("icon", "drawable", getPackageName()));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setBackground(rounded(Color.TRANSPARENT, 36));
        icon.setClipToOutline(true);
        col.addView(icon, new LinearLayout.LayoutParams(dp(140), dp(140)));
        TextView name = text(APP_NAME, 40, TEXT, true);
        name.setPadding(dp(20), dp(26), dp(20), 0);
        name.setGravity(Gravity.CENTER);
        name.setShadowLayer(dp(18), 0, 0, 0xCC2BFFB4);
        name.setLetterSpacing(0.35f);
        col.addView(name, new LinearLayout.LayoutParams(-2, -2));
        f.addView(col, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        TextView hint = text("MENU: options   ·   hold MENU: cursor mode", 14, 0xB3FFFFFF, false);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hp.bottomMargin = dp(30);
        f.addView(hint, hp);

        // Icon rises out of the lights, then the name settles in.
        icon.setAlpha(0f); icon.setScaleX(0.6f); icon.setScaleY(0.6f); icon.setTranslationY(dp(30));
        icon.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0).setStartDelay(350).setDuration(900)
                .setInterpolator(new DecelerateInterpolator(2.2f)).start();
        name.setAlpha(0f);
        name.animate().alpha(1f).setStartDelay(900).setDuration(900).start();
        final TextView nm = name;
        ValueAnimator spacing = ValueAnimator.ofFloat(0.35f, 0.06f);
        spacing.setStartDelay(900);
        spacing.setDuration(1300);
        spacing.setInterpolator(new DecelerateInterpolator(2f));
        spacing.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) { nm.setLetterSpacing((Float) a.getAnimatedValue()); }
        });
        spacing.start();
        hint.setAlpha(0f);
        hint.animate().alpha(1f).setStartDelay(1600).setDuration(700).start();
        splash = f;
        splashAt = SystemClock.uptimeMillis();
        root.addView(f, match());
    }

    void hideSplash() {
        if (splash == null || splash.getVisibility() != View.VISIBLE) return;
        long left = INTRO_MS - (SystemClock.uptimeMillis() - splashAt);
        if (left > 0) {   // let the intro finish first
            hnd.postDelayed(new Runnable() { public void run() { hideSplash(); } }, left);
            return;
        }
        fadeIntroSound();
        splash.animate().alpha(0f).scaleX(1.06f).scaleY(1.06f).setDuration(600).setListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { splash.setVisibility(View.GONE); }
        }).start();
    }

    void buildError() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(BG);
        f.setClickable(true);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(48), dp(40), dp(48), dp(36));
        card.setBackground(rounded(CARD, 24));
        TextView glyph = text("!", 44, ACCENT, true);
        glyph.setGravity(Gravity.CENTER);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(dp(4), ACCENT);
        ring.setColor(alpha(ACCENT, 0x22));
        glyph.setBackground(ring);
        card.addView(glyph, new LinearLayout.LayoutParams(dp(84), dp(84)));
        errorTitle = text("Can't reach " + baseHost, 26, TEXT, true);
        errorTitle.setGravity(Gravity.CENTER);
        errorTitle.setPadding(0, dp(22), 0, dp(8));
        card.addView(errorTitle);
        errorMsg = text("", 16, DIM, false);
        errorMsg.setGravity(Gravity.CENTER);
        errorMsg.setMaxWidth(dp(520));
        errorMsg.setPadding(0, 0, 0, dp(26));
        card.addView(errorMsg);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        TextView retry = button("↻  Try again", new Runnable() { public void run() { retry(); } });
        TextView home = button("⌂  Home", new Runnable() { public void run() { hideError(); web.loadUrl(START_URL); } });
        TextView exit = button("✕  Exit", new Runnable() { public void run() { finish(); } });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.setMargins(dp(8), 0, dp(8), 0);
        row.addView(retry, bp); row.addView(home, bp); row.addView(exit, bp);
        card.addView(row);
        f.addView(card, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        f.setVisibility(View.GONE);
        errorView = f;
        errorView.setTag(retry);
        root.addView(f, match());
    }

    void showError(String detail) {
        mainFrameFailed = true;
        hideSplash();
        boolean off = !online();
        errorTitle.setText(off ? "You're offline" : "Can't reach " + baseHost);
        errorMsg.setText(off ? "Check the Fire TV's network connection. The page will reload by itself when you're back online."
                : "The site didn't respond" + (TextUtils.isEmpty(detail) ? "." : " (" + detail + ")."));
        if (errorView.getVisibility() != View.VISIBLE) {
            errorView.setAlpha(0f);
            errorView.setVisibility(View.VISIBLE);
            errorView.animate().alpha(1f).setDuration(250).setListener(null).start();
        }
        errorView.bringToFront();
        if (panelOpen) { panelScrim.bringToFront(); panel.bringToFront(); }
        updateFocus();
        if (!panelOpen && openDialog() == null) ((View) errorView.getTag()).requestFocus();
    }

    void hideError() {
        mainFrameFailed = false;
        errorView.setVisibility(View.GONE);
        updateFocus();
    }

    // The page may only take focus when no menu, dialog or error page is on top of it.
    void updateFocus() {
        boolean free = !panelOpen && openDialog() == null && errorView.getVisibility() != View.VISIBLE;
        web.setFocusable(free);
        web.setFocusableInTouchMode(free);
        if (free) web.requestFocus();
    }

    void retry() {
        hideError();
        String u = web.getUrl();
        if (u == null || !u.startsWith("http")) web.loadUrl(START_URL); else web.reload();
    }

    boolean online() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo n = cm == null ? null : cm.getActiveNetworkInfo();
        return n != null && n.isConnected();
    }

    void buildHud() {
        hud = text("", 18, TEXT, true);
        hud.setPadding(dp(22), dp(12), dp(22), dp(12));
        hud.setBackground(rounded(0xE6151922, 28));
        hud.setElevation(dp(8));
        hud.setAlpha(0f);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = dp(48);
        root.addView(hud, p);
    }

    void showHud(String msg) {
        hud.setText(msg);
        hud.bringToFront();
        hnd.removeCallbacks(hideHud);
        hud.animate().alpha(1f).translationY(0).setDuration(160).start();
        hnd.postDelayed(hideHud, 1800);
    }

    // ---------------------------------------------------------------- side menu

    void buildPanel() {
        panelScrim = new View(this);
        panelScrim.setBackgroundColor(0x99000000);
        panelScrim.setVisibility(View.GONE);
        panelScrim.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { closePanel(); } });
        root.addView(panelScrim, match());
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        float r = dp(28);
        bg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        panel.setBackground(bg);
        panel.setElevation(dp(24));
        panel.setVisibility(View.GONE);
        root.addView(panel, new FrameLayout.LayoutParams(dp(400), -1, Gravity.END));
    }

    void openPanel() { fillMainMenu(); showPanel(); }

    void showPanel() {
        if (!panelOpen) {
            panelOpen = true;
            panelScrim.setVisibility(View.VISIBLE);
            panelScrim.setAlpha(0f);
            panelScrim.animate().alpha(1f).setDuration(200).start();
            panel.setVisibility(View.VISIBLE);
            panel.setTranslationX(dp(400));
            panel.animate().translationX(0).setDuration(260).setInterpolator(new DecelerateInterpolator(2f)).setListener(null).start();
            panelScrim.bringToFront(); panel.bringToFront(); hud.bringToFront();
            updateFocus();
        }
        panel.post(new Runnable() { public void run() {
            View first = panel.findFocus() != null ? panel.findFocus() : firstFocusable(panel);
            if (first != null) first.requestFocus();
        }});
    }

    View firstFocusable(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.isFocusable() && c.getVisibility() == View.VISIBLE) return c;
            if (c instanceof ViewGroup) { View f = firstFocusable((ViewGroup) c); if (f != null) return f; }
        }
        return null;
    }

    void closePanel() {
        if (!panelOpen) return;
        panelOpen = false;
        panelScrim.animate().alpha(0f).setDuration(180).start();
        panel.animate().translationX(dp(400)).setDuration(200).setListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                if (!panelOpen) { panel.setVisibility(View.GONE); panelScrim.setVisibility(View.GONE); }
            }
        }).start();
        restoreFocus();
    }

    // After an overlay closes: focus the next overlay down, or the page.
    void restoreFocus() {
        updateFocus();
        View dlg = openDialog();
        if (dlg != null) { View f = firstFocusable((ViewGroup) dlg); if (f != null) f.requestFocus(); }
        else if (!panelOpen && errorView.getVisibility() == View.VISIBLE) ((View) errorView.getTag()).requestFocus();
    }

    // Replaces the panel's content with a header and a scrolling list of buttons.
    LinearLayout panelPage(String title, String subtitle) {
        panel.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(28), dp(30), dp(28), dp(14));
        View stripe = new View(this);
        stripe.setBackground(rounded(ACCENT, 3));
        head.addView(stripe, new LinearLayout.LayoutParams(dp(42), dp(5)));
        TextView t = text(title, 26, TEXT, true);
        t.setPadding(0, dp(14), 0, 0);
        head.addView(t);
        if (subtitle != null) {
            TextView st = text(subtitle, 14, DIM, false);
            st.setSingleLine(true);
            st.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            st.setPadding(0, dp(4), 0, 0);
            head.addView(st);
        }
        panel.addView(head);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(6), dp(20), dp(28));
        sv.addView(list);
        panel.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return list;
    }

    TextView addItem(LinearLayout list, String label, Runnable r) {
        TextView b = button(label, r);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(4), 0, dp(4));
        list.addView(b, p);
        return b;
    }

    void addSection(LinearLayout list, String label) {
        TextView t = text(label.toUpperCase(), 12, DIM, true);
        t.setLetterSpacing(0.12f);
        t.setPadding(dp(6), dp(16), 0, dp(4));
        list.addView(t);
    }

    void fillMainMenu() {
        String cur = web.getUrl();
        LinearLayout l = panelPage(APP_NAME, cur == null ? baseHost : cur.replaceFirst("^https?://", ""));
        if (BROWSER) addItem(l, "⌕   Search or type address", new Runnable() { public void run() { closePanel(); askUrl(); } });
        addItem(l, "⌂   Home", new Runnable() { public void run() { closePanel(); hideError(); web.loadUrl(START_URL); } });
        if (web.canGoBack()) addItem(l, "←   Back", new Runnable() { public void run() { closePanel(); web.goBack(); } });
        if (web.canGoForward()) addItem(l, "→   Forward", new Runnable() { public void run() { closePanel(); web.goForward(); } });
        addItem(l, "↻   Reload", new Runnable() { public void run() { closePanel(); retry(); } });
        if (BROWSER) {
            addSection(l, "Bookmarks");
            addItem(l, "☆   Bookmark this page", new Runnable() { public void run() { addBookmark(); } });
            addItem(l, "★   Bookmarks (" + bookmarks().length() + ")", new Runnable() { public void run() { showBookmarks(); } });
        }
        addSection(l, "Remote & display");
        final TextView mode = addItem(l, modeLabel(), null);
        mode.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggleCursor(); mode.setText(modeLabel()); } });
        final TextView z = addItem(l, zoomLabel(), null);
        z.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stepZoom(1, true); z.setText(zoomLabel()); } });
        z.setOnKeyListener(new View.OnKeyListener() {
            public boolean onKey(View v, int k, KeyEvent e) {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (k == KeyEvent.KEYCODE_DPAD_LEFT) { stepZoom(-1, false); z.setText(zoomLabel()); return true; }
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT) { stepZoom(1, false); z.setText(zoomLabel()); return true; }
                return false;
            }
        });
        final TextView snd = addItem(l, soundLabel(), null);
        snd.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            boolean on = !prefs.getBoolean("introSound", true);
            prefs.edit().putBoolean("introSound", on).apply();
            snd.setText(soundLabel());
            if (on) playIntroSound();
        }});
        final TextView sl = addItem(l, sleepLabel(), null);
        sl.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { cycleSleep(); sl.setText(sleepLabel()); } });
        if (ADBLOCK) {
            final TextView ab = addItem(l, adLabel(), null);
            ab.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                adblockOn = !adblockOn; prefs.edit().putBoolean("adblock", adblockOn).apply(); ab.setText(adLabel()); web.reload();
            }});
        }
        addSection(l, "App");
        if (!UPDATE_REPO.isEmpty()) addItem(l, "⇩   Check for updates", new Runnable() { public void run() { closePanel(); checkUpdate(true); } });
        final TextView clear = addItem(l, "⌫   Clear cookies & data", null);
        clear.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (!"armed".equals(clear.getTag())) { clear.setTag("armed"); clear.setText("⌫   Press again to sign out & clear"); return; }
            clearData(); closePanel();
        }});
        addItem(l, "✕   Exit " + APP_NAME, new Runnable() { public void run() { finish(); } });
        TextView about = text("Build " + VERSION_CODE + (LOCK_TO_SITE ? "  ·  locked to " + baseHost : ""), 12, DIM, false);
        about.setPadding(dp(6), dp(18), 0, 0);
        l.addView(about);
    }

    String modeLabel() { return cursorMode ? "◉   Remote: cursor  (switch to D-pad)" : "✥   Remote: D-pad  (switch to cursor)"; }
    String zoomLabel() { return "A   Text size: " + zoom + "%   ‹ ›"; }
    String sleepLabel() {
        if (sleepMinutes == 0) return "☾   Sleep timer: off";
        long left = Math.max(0, (sleepAt - SystemClock.uptimeMillis()) / 60000 + 1);
        return "☾   Sleep timer: " + sleepMinutes + " min (" + left + " left)";
    }
    String soundLabel() { return prefs.getBoolean("introSound", true) ? "♪   Intro sound: on" : "♪   Intro sound: off"; }
    String adLabel() { return adblockOn ? "⛨   Ad blocking: on" : "⛨   Ad blocking: off"; }

    static final int[] ZOOMS = {75, 85, 100, 115, 130, 150, 175, 200};
    void stepZoom(int dir, boolean wrap) {
        int i = 0;
        for (int j = 0; j < ZOOMS.length; j++) if (ZOOMS[j] <= zoom) i = j;
        i += dir;
        if (i >= ZOOMS.length) i = wrap ? 0 : ZOOMS.length - 1;
        if (i < 0) i = 0;
        zoom = ZOOMS[i];
        web.getSettings().setTextZoom(zoom);
        prefs.edit().putInt("zoom", zoom).apply();
    }

    static final int[] SLEEPS = {0, 15, 30, 60, 90, 120};
    void cycleSleep() {
        int i = 0;
        for (int j = 0; j < SLEEPS.length; j++) if (SLEEPS[j] == sleepMinutes) i = j;
        sleepMinutes = SLEEPS[(i + 1) % SLEEPS.length];
        hnd.removeCallbacks(sleepRun);
        if (sleepMinutes > 0) {
            sleepAt = SystemClock.uptimeMillis() + sleepMinutes * 60000L;
            hnd.postAtTime(sleepRun, sleepAt);
        }
    }

    void toggleCursor() {
        cursorMode = !cursorMode;
        pointer.invalidate();
        showHud(cursorMode ? "Cursor mode: arrows move the pointer" : "D-pad mode: arrows move between items");
    }

    void clearData() {
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        WebStorage.getInstance().deleteAllData();
        web.clearCache(true);
        web.clearHistory();
        prefs.edit().remove("last").apply();
        web.loadUrl(START_URL);
        showHud("Cleared. You're signed out.");
    }

    // ---------------------------------------------------------------- bookmarks

    JSONArray bookmarks() {
        try { return new JSONArray(prefs.getString("bookmarks", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    void addBookmark() {
        String u = web.getUrl();
        if (u == null || !u.startsWith("http")) return;
        try {
            JSONArray a = bookmarks();
            for (int i = 0; i < a.length(); i++) if (u.equals(a.getJSONObject(i).optString("url"))) { showHud("Already bookmarked"); return; }
            JSONObject o = new JSONObject();
            String title = web.getTitle();
            o.put("title", TextUtils.isEmpty(title) ? hostOf(u) : title);
            o.put("url", u);
            a.put(o);
            prefs.edit().putString("bookmarks", a.toString()).apply();
            showHud("★  Bookmarked");
            fillMainMenu();
            showPanel();
        } catch (Exception e) { }
    }

    void showBookmarks() {
        final JSONArray a = bookmarks();
        LinearLayout l = panelPage("Bookmarks", a.length() == 0 ? "Nothing saved yet" : "Centre: open   ·   Right: delete");
        for (int i = 0; i < a.length(); i++) {
            final int idx = i;
            final JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            TextView b = addItem(l, "★   " + o.optString("title"), new Runnable() { public void run() {
                closePanel(); hideError(); web.loadUrl(o.optString("url"));
            }});
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int k, KeyEvent e) {
                    if (k != KeyEvent.KEYCODE_DPAD_RIGHT || e.getAction() != KeyEvent.ACTION_DOWN) return false;
                    JSONArray n = new JSONArray();
                    for (int j = 0; j < a.length(); j++) if (j != idx) n.put(a.opt(j));
                    prefs.edit().putString("bookmarks", n.toString()).apply();
                    showHud("Bookmark deleted");
                    showBookmarks();
                    return true;
                }
            });
        }
        addItem(l, "‹   Back to menu", new Runnable() { public void run() { fillMainMenu(); showPanel(); } });
        showPanel();
    }

    // ---------------------------------------------------------------- address bar

    void askUrl() {
        final FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0xB3000000);
        scrim.setClickable(true);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(32), dp(28), dp(32), dp(28));
        card.setBackground(rounded(CARD, 22));
        TextView title = text("Search or type an address", 22, TEXT, true);
        card.addView(title);
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        in.setImeOptions(EditorInfo.IME_ACTION_GO);
        in.setTextColor(TEXT);
        in.setHintTextColor(DIM);
        in.setHint("example.com or search words");
        in.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        in.setPadding(dp(18), dp(14), dp(18), dp(14));
        StateListDrawable sl = new StateListDrawable();
        GradientDrawable on = rounded(0xFF0F1218, 12); on.setStroke(dp(3), ACCENT);
        GradientDrawable off = rounded(0xFF0F1218, 12); off.setStroke(dp(2), 0x33FFFFFF);
        sl.addState(new int[]{android.R.attr.state_focused}, on);
        sl.addState(new int[]{}, off);
        in.setBackground(sl);
        String cur = web.getUrl();
        in.setText(cur == null ? "" : cur);
        in.selectAll();
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(620), -2);
        ip.setMargins(0, dp(18), 0, dp(18));
        card.addView(in, ip);
        final Runnable close = new Runnable() { public void run() {
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(in.getWindowToken(), 0);
            root.removeView(scrim); restoreFocus();
        }};
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.setMargins(dp(12), 0, 0, 0);
        row.addView(button("Cancel", close), bp);
        row.addView(button("Go  →", new Runnable() { public void run() { String t = in.getText().toString(); close.run(); go(t); } }), bp);
        card.addView(row);
        in.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int a, KeyEvent ev) { String t = in.getText().toString(); close.run(); go(t); return true; }
        });
        scrim.addView(card, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        scrim.setTag("dialog");
        root.addView(scrim, match());
        updateFocus();
        in.requestFocus();
        in.postDelayed(new Runnable() { public void run() {
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(in, InputMethodManager.SHOW_IMPLICIT);
        }}, 150);
    }

    View openDialog() {
        for (int i = root.getChildCount() - 1; i >= 0; i--) if ("dialog".equals(root.getChildAt(i).getTag())) return root.getChildAt(i);
        return null;
    }

    void go(String t) {
        t = t.trim();
        if (t.length() == 0) return;
        String u;
        if (t.startsWith("http://") || t.startsWith("https://")) u = t;
        else if (t.indexOf(' ') < 0 && (t.indexOf('.') > 0 || t.startsWith("localhost"))) u = (t.startsWith("localhost") ? "http://" : "https://") + t;
        else {
            try { u = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8"); }
            catch (java.io.UnsupportedEncodingException e) { return; }
        }
        hideError();
        web.loadUrl(u);
    }

    // ================================================================ web clients

    static String hostOf(String url) {
        try {
            String h = Uri.parse(url).getHost();
            if (h == null) return "";
            h = h.toLowerCase();
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) { return ""; }
    }

    boolean allowed(String url) {
        if (!LOCK_TO_SITE) return true;
        String h = hostOf(url);
        return h.equals(baseHost) || h.endsWith("." + baseHost) || baseHost.endsWith("." + h);
    }

    static boolean isAd(String host) {
        if (host == null) return false;
        String h = host.toLowerCase();
        while (true) {
            if (AD_SET.contains(h)) return true;
            int dot = h.indexOf('.');
            if (dot < 0) return false;
            h = h.substring(dot + 1);
            if (h.indexOf('.') < 0) return false;
        }
    }

    class Client extends WebViewClient {
        // Android 7+ (no @Override: the build compiles against Android 6)
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String url = r.getUrl().toString();
            if (!r.isForMainFrame() && (url.startsWith("http://") || url.startsWith("https://"))) return false;
            return shouldOverrideUrlLoading(v, url);
        }

        @SuppressWarnings("deprecation")
        @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
            if (url == null || url.startsWith("about:") || url.startsWith("data:") || url.startsWith("blob:") || url.startsWith("javascript:")) return false;
            if (url.startsWith("http://") || url.startsWith("https://")) {
                if (allowed(url)) return false;
                showHud("This app stays on " + baseHost);
                return true;
            }
            // Other schemes (intent:, market:, ...) go to Android.
            try {
                Intent i = url.startsWith("intent:") ? Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                        : new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                i.setSelector(null);
                try {
                    startActivity(i);
                } catch (ActivityNotFoundException e) {
                    String fb = i.getStringExtra("browser_fallback_url");
                    if (fb != null && (fb.startsWith("http://") || fb.startsWith("https://")) && allowed(fb)) v.loadUrl(fb);
                    else showHud("No app on this TV can open that link");
                }
            } catch (Exception e) {
                showHud("Can't open that link");
            }
            return true;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
            if (adblockOn && !req.isForMainFrame() && isAd(req.getUrl().getHost()))
                return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
            return null;
        }

        @Override public void onPageStarted(WebView v, String url, Bitmap fav) {
            loadBar.start();
        }

        @Override public void onPageFinished(WebView v, String url) {
            loadBar.finish();
            if (!mainFrameFailed) {
                firstLoadDone = true;
                hnd.removeCallbacks(readyPoll);
                hnd.post(readyPoll);
            }
            v.evaluateJavascript(pageCall(BROWSER ? "sweep()" : "noPip()"), null);
        }

        @SuppressWarnings("deprecation")
        @Override public void onReceivedError(WebView v, int code, String desc, String failingUrl) {
            if (Build.VERSION.SDK_INT >= 23) return; // handled below
            failMain(v, desc);
        }

        @Override public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
            if (req.isForMainFrame()) failMain(v, String.valueOf(err.getDescription()));
        }

        void failMain(WebView v, String desc) {
            showError(desc == null ? "" : desc.replace("net::", "").replace("ERR_", "").replace('_', ' ').toLowerCase());
        }
    }

    // Fullscreen video support
    class FsClient extends WebChromeClient {
        View custom; CustomViewCallback cb;
        @Override public void onShowCustomView(View v, CustomViewCallback c) {
            if (custom != null) { c.onCustomViewHidden(); return; }
            custom = v; cb = c; inFs = true;
            root.addView(v, match());
            hud.bringToFront();
            web.setVisibility(View.GONE); pointer.setVisibility(View.GONE);
            setKeepAwake(true);
        }
        @Override public void onHideCustomView() {
            if (custom == null) return;
            root.removeView(custom); custom = null; inFs = false;
            web.setVisibility(View.VISIBLE); pointer.setVisibility(View.VISIBLE);
            if (cb != null) cb.onCustomViewHidden();
            cb = null;
            updateFocus();
        }
        @Override public void onProgressChanged(WebView v, int p) { loadBar.progress(p); }
        @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
            String t = m.message();
            if (t != null && t.startsWith("[sw]")) android.util.Log.i("sitewrap", t);
            return false;
        }
    }

    // Keep the screen on only while something is playing, so the Fire TV screensaver still works.
    void setKeepAwake(boolean on) {
        if (on == keepAwake) return;
        keepAwake = on;
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    static int blend(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) * t + Color.red(b) * (1 - t)),
                (int) (Color.green(a) * t + Color.green(b) * (1 - t)),
                (int) (Color.blue(a) * t + Color.blue(b) * (1 - t)));
    }

    // ================================================================ intro sound

    // An original intro sound made in code (no audio file): a soft low boom, a shimmering chord
    // that swells in, rising chime notes and a final high shimmer. 5 seconds.
    static short[] introSound(int rate) {
        int n = rate * 5;
        float[] out = new float[n];
        double twoPi = 2 * Math.PI;
        double ph = 0;
        for (int i = 0; i < (int) (rate * 2.4); i++) {           // low boom, 95 -> 46 Hz
            double t = i / (double) rate;
            double f = 46 + 49 * Math.exp(-t * 4.5);
            ph += twoPi * f / rate;
            double env = Math.min(1.0, t / 0.015) * Math.exp(-t * 1.8);
            out[i] += (float) (0.55 * env * Math.sin(ph));
        }
        double[] chord = {110.0, 164.81, 220.0, 277.18, 329.63, 493.88};
        for (int k = 0; k < chord.length; k++) {                  // shimmering chord: swell, hold, fade
            for (int s = -1; s <= 1; s += 2) {
                double ff = chord[k] + s * 0.6 * (1 + k * 0.3);
                for (int i = (int) (rate * 0.2); i < n; i++) {
                    double t = i / (double) rate - 0.2;
                    double att = Math.min(1.0, t / 1.4); att *= att;
                    double rel = t < 3.0 ? 1.0 : Math.max(0.0, 1 - (t - 3.0) / 1.7);
                    double trem = 0.85 + 0.15 * Math.sin(twoPi * (2.6 + k * 0.35) * t);
                    out[i] += (float) (0.045 * att * rel * trem * Math.sin(twoPi * ff * t + k));
                }
            }
        }
        double[][] chimes = {{0.8, 659.25, 1}, {1.05, 880.0, 1}, {1.3, 1108.73, 1}, {1.55, 1318.51, 1}, {2.7, 1760.0, 0.6}, {2.95, 2217.46, 0.45}};
        for (double[] c : chimes) {                               // rising chimes, then a high shimmer
            int s0 = (int) (rate * c[0]);
            for (int i = s0; i < Math.min(n, s0 + (int) (rate * 2.2)); i++) {
                double t = (i - s0) / (double) rate;
                double env = Math.min(1.0, t / 0.004) * Math.exp(-t * 2.6);
                out[i] += (float) (0.12 * c[2] * env * (Math.sin(twoPi * c[1] * t) + 0.35 * Math.sin(twoPi * c[1] * 2.76 * t) * Math.exp(-t * 6)));
            }
        }
        float peak = 1e-6f;
        for (float v : out) peak = Math.max(peak, Math.abs(v));
        int fade = (int) (rate * 0.3);
        short[] pcm = new short[n];
        for (int i = 0; i < n; i++) pcm[i] = (short) (32767 * 0.7f * out[i] / peak * Math.min(1f, (n - 1 - i) / (float) fade));
        return pcm;
    }

    android.media.MediaPlayer introPlayer;

    // A custom sound built in (INTRO_SOUND) plays instead of the generated one, and fades out when the intro ends.
    void playIntroSound() {
        stopIntroSound();
        int id = getResources().getIdentifier("intro", "raw", getPackageName());
        if (id != 0) {
            try {
                introPlayer = android.media.MediaPlayer.create(this, id);
                if (introPlayer != null) {
                    introPlayer.start();
                    // never longer than the intro plus a little, even if the page is already loaded
                    hnd.postDelayed(new Runnable() { public void run() {
                        if (splash == null || splash.getVisibility() != View.VISIBLE) fadeIntroSound();
                    }}, INTRO_MS + 600);
                }
            } catch (Exception e) { }
            return;
        }
        new Thread(new Runnable() { public void run() {
            try {
                int rate = 44100;
                short[] pcm = introSound(rate);
                final android.media.AudioTrack track = new android.media.AudioTrack(AudioManager.STREAM_MUSIC, rate,
                        android.media.AudioFormat.CHANNEL_OUT_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT,
                        pcm.length * 2, android.media.AudioTrack.MODE_STATIC);
                track.write(pcm, 0, pcm.length);
                track.play();
                hnd.postDelayed(new Runnable() { public void run() {
                    try { track.stop(); } catch (Exception e) { }
                    track.release();
                }}, 5600);
            } catch (Exception e) { }
        }}).start();
    }

    void fadeIntroSound() {
        final android.media.MediaPlayer mp = introPlayer;
        if (mp == null) return;
        introPlayer = null;
        ValueAnimator a = ValueAnimator.ofFloat(1f, 0f);
        a.setDuration(1200);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator v) { try { float f = (Float) v.getAnimatedValue(); mp.setVolume(f, f); } catch (Exception e) { } }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) { try { mp.stop(); } catch (Exception e) { } mp.release(); }
        });
        a.start();
    }

    void stopIntroSound() {
        if (introPlayer == null) return;
        try { introPlayer.stop(); } catch (Exception e) { }
        introPlayer.release();
        introPlayer = null;
    }

    // ================================================================ custom views

    // Thin accent-coloured loading bar along the top edge.
    class LoadBar extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float shown = 0f; boolean active = false;
        ValueAnimator anim;
        LoadBar(Context c) { super(c); }
        void start() { active = true; animateTo(0.08f, 200); setAlpha(1f); }
        void progress(int pct) { if (active) animateTo(Math.max(shown, pct / 100f), 300); }
        void finish() {
            animateTo(1f, 180);
            active = false;
            animate().alpha(0f).setStartDelay(250).setDuration(300).start();
        }
        void animateTo(float to, long ms) {
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(shown, to);
            anim.setDuration(ms);
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator a) { shown = (Float) a.getAnimatedValue(); invalidate(); }
            });
            anim.start();
            animate().cancel(); if (active) setAlpha(1f);
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth() * shown;
            if (w <= 0) return;
            p.setShader(new LinearGradient(0, 0, w, 0, alpha(ACCENT, 0x55), ACCENT, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, getHeight(), p);
            p.setShader(null);
            p.setColor(Color.WHITE);
            p.setAlpha(170);
            c.drawRect(Math.max(0, w - dp(30)), 0, w, getHeight(), p);
        }
    }

    // Northern lights for the intro: aurora curtains drawn small and scaled up (a soft glow that is
    // cheap enough for a Fire TV stick), twinkling stars and a mountain skyline.
    class Aurora extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), glow = new Paint(Paint.FILTER_BITMAP_FLAG), star = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[] colors = {0xFF2BFFB4, 0xFF32E1FF, 0xFF9B5CFF, 0xFF5BFF7A};
        final long t0 = SystemClock.uptimeMillis();
        Bitmap buf; Canvas bc; Shader sky; Path hills;
        final Bitmap[] rays = new Bitmap[colors.length];   // one pre-drawn gradient ray per colour
        final android.graphics.RectF rr = new android.graphics.RectF();
        final android.graphics.Rect dst = new android.graphics.Rect();
        float[] sx, sy, sr, sp;
        Aurora(Context c) {
            super(c);
            glow.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD));
            star.setColor(Color.WHITE);
            Paint p = new Paint();
            for (int b = 0; b < colors.length; b++) {
                rays[b] = Bitmap.createBitmap(1, 64, Bitmap.Config.ARGB_8888);
                p.setShader(new LinearGradient(0, 0, 0, 64, new int[]{alpha(colors[b], 0), alpha(colors[b], 120), alpha(blend(colors[b], Color.WHITE, 0.6f), 245)},
                        new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
                new Canvas(rays[b]).drawRect(0, 0, 1, 64, p);
            }
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            if (w == 0 || h == 0) return;
            buf = Bitmap.createBitmap(Math.max(64, w / 6), Math.max(36, h / 6), Bitmap.Config.ARGB_8888);
            bc = new Canvas(buf);
            sky = new LinearGradient(0, 0, 0, h, new int[]{0xFF01020A, 0xFF04102A, 0xFF0A2236, 0xFF06151C}, new float[]{0f, 0.45f, 0.8f, 1f}, Shader.TileMode.CLAMP);
            java.util.Random r = new java.util.Random(7);
            int n = 160;
            sx = new float[n]; sy = new float[n]; sr = new float[n]; sp = new float[n];
            for (int i = 0; i < n; i++) {
                sx[i] = r.nextFloat() * w; sy[i] = r.nextFloat() * h * 0.75f;
                sr[i] = dp(0.6f + r.nextFloat() * 1.3f); sp[i] = r.nextFloat() * 6.28f;
            }
            hills = new Path();
            hills.moveTo(0, h);
            for (int x = 0; x <= w; x += Math.max(4, w / 120)) {
                float y = h * 0.86f - (float) (Math.sin(x * 0.004) * h * 0.04 + Math.sin(x * 0.011 + 1.3) * h * 0.025 + Math.abs(Math.sin(x * 0.0023 + 0.4)) * h * 0.08);
                hills.lineTo(x, y);
            }
            hills.lineTo(w, h);
            hills.close();
        }
        @Override protected void onDraw(Canvas c) {
            if (buf == null) return;
            int w = getWidth(), h = getHeight();
            float t = (SystemClock.uptimeMillis() - t0) / 1000f;
            float fadeIn = Math.min(1f, t / 1.6f);

            paint.setShader(sky);
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            for (int i = 0; i < sx.length; i++) {
                star.setAlpha((int) (255 * (0.35f + 0.65f * Math.abs(Math.sin(t * 1.3f + sp[i])))));
                c.drawCircle(sx[i], sy[i], sr[i], star);
            }

            // Aurora into the small buffer: each band is a curtain of vertical rays hanging from a wavy line.
            buf.eraseColor(Color.TRANSPARENT);
            int bw = buf.getWidth(), bh = buf.getHeight();
            for (int b = 0; b < colors.length; b++) {
                float base = bh * (0.22f + b * 0.09f), amp = bh * (0.07f + 0.03f * b), speed = 0.35f + b * 0.12f;
                for (int x = 0; x < bw; x++) {
                    float fx = x / (float) bw;
                    float yLow = base + amp * (float) Math.sin(fx * 5.2f + t * speed + b * 1.7f)
                            + amp * 0.5f * (float) Math.sin(fx * 11.3f - t * speed * 1.6f + b);
                    float len = bh * (0.16f + 0.11f * (float) Math.sin(fx * 7.1f + t * 0.8f + b * 2.1f));
                    float ray = 0.55f + 0.45f * (float) Math.sin(fx * 63f + t * 2.4f + b * 3f);
                    float edge = (float) Math.sin(Math.PI * fx);           // fade towards the sides
                    float a = 0.55f * ray * edge * fadeIn * (0.75f + 0.25f * (float) Math.sin(t * 0.9f + b));
                    if (a <= 0.01f) continue;
                    paint.setAlpha((int) (255 * Math.min(1f, a)));
                    rr.set(x, yLow - len, x + 1.3f, yLow + 2);
                    bc.drawBitmap(rays[b], null, rr, paint);
                }
            }
            paint.setAlpha(255);
            dst.set(0, 0, w, h);
            c.drawBitmap(buf, null, dst, glow);
            glow.setAlpha(110);
            c.save();
            c.scale(1.04f, 1.12f, w / 2f, h * 0.3f);   // a wider, softer copy for the glow
            c.drawBitmap(buf, null, dst, glow);
            c.restore();
            glow.setAlpha(255);

            paint.setColor(0xFF020509);
            c.drawPath(hills, paint);
            if (splash != null && splash.getVisibility() == View.VISIBLE) postInvalidateOnAnimation();
        }
    }

    // Mouse-style pointer for cursor mode, with a ripple when it clicks.
    class PointerView extends View {
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), shadow = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path arrow = new Path();
        float ripple = 0f; float rx, ry;
        PointerView(Context c) {
            super(c);
            float s = dp(1);
            arrow.moveTo(0, 0); arrow.lineTo(0, 26 * s); arrow.lineTo(7 * s, 20 * s); arrow.lineTo(12 * s, 31 * s);
            arrow.lineTo(17 * s, 29 * s); arrow.lineTo(12 * s, 18 * s); arrow.lineTo(21 * s, 18 * s); arrow.close();
            fill.setColor(Color.WHITE);
            edge.setColor(0xFF101318); edge.setStyle(Paint.Style.STROKE); edge.setStrokeWidth(2 * s); edge.setStrokeJoin(Paint.Join.ROUND);
            shadow.setColor(0x66000000);
            ring.setColor(ACCENT); ring.setStyle(Paint.Style.STROKE); ring.setStrokeWidth(4 * s);
        }
        void click(float x, float y) {
            rx = x; ry = y;
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(380);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator v) { ripple = (Float) v.getAnimatedValue(); invalidate(); }
            });
            a.start();
        }
        @Override protected void onDraw(Canvas c) {
            if (!cursorMode) return;
            if (ripple > 0f && ripple < 1f) {
                ring.setAlpha((int) (255 * (1 - ripple)));
                c.drawCircle(rx, ry, dp(8) + dp(26) * ripple, ring);
            }
            c.save();
            c.translate(cx + dp(2), cy + dp(3));
            c.drawPath(arrow, shadow);
            c.restore();
            c.save();
            c.translate(cx, cy);
            c.drawPath(arrow, fill);
            c.drawPath(arrow, edge);
            c.restore();
        }
    }

    // ================================================================ remote keys

    void tap(float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent u = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        web.dispatchTouchEvent(d); web.dispatchTouchEvent(u);
        d.recycle(); u.recycle();
    }

    void adjustVolume(int dir) {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
    }

    void media(final int k, String js, final String hudText) {
        web.evaluateJavascript(onVideo(js), new ValueCallback<String>() {
            public void onReceiveValue(String r) {
                if (r != null && r.contains("none")) {
                    // No <video> found: tap the middle of the screen, which starts most players.
                    if (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) tap(root.getWidth() / 2f, root.getHeight() / 2f);
                    return;
                }
                if (r != null && r.contains("playing")) showHud("▶  Play");
                else if (r != null && r.contains("paused")) showHud("❚❚  Pause");
                else if (hudText != null) showHud(hudText);
            }
        });
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        final int k = e.getKeyCode();
        final boolean down = e.getAction() == KeyEvent.ACTION_DOWN;

        // Any key skips the rest of the intro once the page has loaded.
        if (splash != null && splash.getVisibility() == View.VISIBLE && firstLoadDone && k != KeyEvent.KEYCODE_BACK) {
            if (down) { splashAt = 0; hideSplash(); }
            return true;
        }

        // Menu: short press opens the menu, hold switches cursor / D-pad mode.
        if (k == KeyEvent.KEYCODE_MENU) {
            if (down && e.getRepeatCount() == 1) {
                menuLong = true;
                if (!panelOpen && openDialog() == null) toggleCursor();
            } else if (e.getAction() == KeyEvent.ACTION_UP) {
                if (!menuLong) {
                    if (openDialog() != null) { /* ignore */ }
                    else if (panelOpen) closePanel();
                    else openPanel();
                }
                menuLong = false;
            }
            return true;
        }

        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (down) adjustVolume(k == KeyEvent.KEYCODE_VOLUME_UP ? AudioManager.ADJUST_RAISE
                    : k == KeyEvent.KEYCODE_VOLUME_DOWN ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_TOGGLE_MUTE);
            return true;
        }

        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (down && e.getRepeatCount() == 0) {
                View dlg = openDialog();
                if (dlg != null) { root.removeView(dlg); restoreFocus(); }
                else if (panelOpen) closePanel();
                else if (inFs) fsClient.onHideCustomView();
                else if (errorView.getVisibility() == View.VISIBLE) { if (web.canGoBack()) { hideError(); web.goBack(); } else confirmExit(); }
                else if (BROWSER && SystemClock.uptimeMillis() - lastPageCloseAt > 2500) {
                    web.evaluateJavascript(pageCall("back()"), new ValueCallback<String>() {
                        public void onReceiveValue(String r) {
                            if (r != null && r.contains("closed")) { lastPageCloseAt = SystemClock.uptimeMillis(); return; }
                            pageBack();
                        }
                    });
                }
                else pageBack();
            }
            return true;
        }

        // Overlays (menu, dialog, error page) use normal focus navigation.
        if (panelOpen || openDialog() != null || errorView.getVisibility() == View.VISIBLE) return super.dispatchKeyEvent(e);

        String js = null, label = null;
        switch (k) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: js = "if(v.paused){v.play();return 'playing';}v.pause();return 'paused';"; break;
            case KeyEvent.KEYCODE_MEDIA_PLAY: js = "v.play();return 'playing';"; break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_STOP: js = "v.pause();return 'paused';"; break;
            case KeyEvent.KEYCODE_MEDIA_REWIND: if (!cursorMode) { js = "v.currentTime=Math.max(0,v.currentTime-10);"; label = "«  10 s"; } break;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: if (!cursorMode) { js = "v.currentTime=v.currentTime+10;"; label = "10 s  »"; } break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: js = "v.currentTime=0;"; label = "⏮  Start"; break;
            case KeyEvent.KEYCODE_MEDIA_NEXT: js = "if(isFinite(v.duration))v.currentTime=Math.max(0,v.duration-1);"; label = "⏭  End"; break;
        }
        if (js != null) {
            // Holding Rewind / Fast-forward keeps skipping; other media keys act once per press.
            boolean repeats = k == KeyEvent.KEYCODE_MEDIA_REWIND || k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
            if (down && (repeats || e.getRepeatCount() == 0)) media(k, js, label);
            return true;
        }

        // D-pad mode: the page script decides who handles each key. Browser build: the app navigates
        // everywhere. Other apps: the site's own navigation, except while a video player is on screen,
        // where the app moves between the player's buttons so the player can't use the arrows to skip.
        if (!cursorMode && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) {
            if (down && e.getRepeatCount() == 0) {
                web.evaluateJavascript(pageCall("ok(" + BROWSER + ")"), new ValueCallback<String>() {
                    public void onReceiveValue(String r) {
                        if (r != null && r.contains("played")) { showHud("▶  Play"); return; }
                        if (r != null && r.contains("paused")) { showHud("❚❚  Pause"); return; }
                        if (r != null && r.contains("clicked")) return;
                        Matcher m = r == null ? null : Pattern.compile("tap:(-?\\d+),(-?\\d+)").matcher(r);
                        if (m != null && m.find()) {
                            int[] loc = new int[2];
                            web.getLocationInWindow(loc);
                            float x = Integer.parseInt(m.group(1)), y = Integer.parseInt(m.group(2));
                            if (x >= 0 && y >= 0 && x < web.getWidth() && y < web.getHeight()) { tap(x, y); return; }
                        }
                        long t = SystemClock.uptimeMillis();
                        web.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0));
                        web.dispatchKeyEvent(new KeyEvent(t, t + 40, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0));
                    }
                });
            }
            return true;
        }

        if (!cursorMode && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (down && (e.getRepeatCount() == 0 || SystemClock.uptimeMillis() - navSentAt > 600 || !navBusy)) {
                char d = k == KeyEvent.KEYCODE_DPAD_UP ? 'u' : k == KeyEvent.KEYCODE_DPAD_DOWN ? 'd' : k == KeyEvent.KEYCODE_DPAD_LEFT ? 'l' : 'r';
                navBusy = true;
                navSentAt = SystemClock.uptimeMillis();
                web.evaluateJavascript(pageCall("key('" + d + "'," + BROWSER + ")"), new ValueCallback<String>() {
                    public void onReceiveValue(String r) {
                        navBusy = false;
                        boolean toPage = r == null || "null".equals(r) ? !BROWSER : (r.contains("pass") || r.contains("site"));
                        if (!toPage) return;
                        long t = SystemClock.uptimeMillis();
                        web.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0));
                        web.dispatchKeyEvent(new KeyEvent(t, t + 40, KeyEvent.ACTION_UP, k, 0));
                    }
                });
            }
            return true;
        }

        if (!cursorMode) return super.dispatchKeyEvent(e);

        float step = dp(9) + Math.min(e.getRepeatCount(), 20) * dp(2);
        int w = root.getWidth(), h = root.getHeight();
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (!down) return true;
                if (k == KeyEvent.KEYCODE_DPAD_LEFT) cx -= step;
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT) cx += step;
                if (k == KeyEvent.KEYCODE_DPAD_UP) cy -= step;
                if (k == KeyEvent.KEYCODE_DPAD_DOWN) cy += step;
                // push against an edge to scroll the page
                if (cx < 0) { cx = 0; web.scrollBy(-dp(30), 0); }
                if (cx > w - 1) { cx = w - 1; web.scrollBy(dp(30), 0); }
                if (cy < 0) { cy = 0; web.scrollBy(0, -dp(40)); }
                if (cy > h - 1) { cy = h - 1; web.scrollBy(0, dp(40)); }
                pointer.invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (down && e.getRepeatCount() == 0) { pointer.click(cx, cy); tap(cx, cy); }
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (down) web.scrollBy(0, -web.getHeight() / 2);
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (down) web.scrollBy(0, web.getHeight() / 2);
                return true;
        }
        return super.dispatchKeyEvent(e);
    }

    long lastPageCloseAt = 0;
    void pageBack() {
        lastPageCloseAt = 0;
        if (web.canGoBack()) { web.goBack(); return; }
        // No history (e.g. the app reopened on the last page you watched): go to the home page first.
        if (!isHome(web.getUrl())) { web.loadUrl(START_URL); showHud("⌂  Home"); return; }
        confirmExit();
    }

    static String norm(String u) {
        if (u == null) return "";
        u = u.replaceFirst("^https?://(www\\.)?", "").replaceFirst("#.*$", "");
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u.toLowerCase();
    }
    static boolean isHome(String u) { return norm(u).equals(norm(START_URL)); }

    void confirmExit() {
        long now = SystemClock.uptimeMillis();
        if (now - lastBackAt < 2200) { finish(); return; }
        lastBackAt = now;
        showHud("Press Back again to exit");
    }

    // ================================================================ updates

    // Looks for a newer build in the GitHub release app-<slug> ("versionCode: N" in its notes).
    void checkUpdate(final boolean manual) {
        if (manual) showHud("Checking for updates…");
        new Thread(new Runnable() { public void run() {
            int newest = 0; String apk = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + UPDATE_REPO + "/releases/tags/" + UPDATE_TAG).openConnection();
                c.setConnectTimeout(10000); c.setReadTimeout(10000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "sitewrap-app");
                if (c.getResponseCode() == 200) {
                    JSONObject rel = new JSONObject(readAll(c.getInputStream()));
                    Matcher m = Pattern.compile("versionCode:\\s*(\\d+)").matcher(rel.optString("body"));
                    if (m.find()) newest = Integer.parseInt(m.group(1));
                    JSONArray assets = rel.optJSONArray("assets");
                    for (int i = 0; assets != null && i < assets.length(); i++) {
                        String n = assets.getJSONObject(i).optString("name");
                        if (n.endsWith(".apk")) apk = assets.getJSONObject(i).optString("browser_download_url");
                    }
                }
                c.disconnect();
            } catch (Exception e) { }
            final int nv = newest; final String url = apk;
            hnd.post(new Runnable() { public void run() {
                prefs.edit().putLong("updChecked", System.currentTimeMillis()).apply();
                if (nv > VERSION_CODE && url != null) offerUpdate(url);
                else if (manual) showHud(url == null && nv == 0 ? "Couldn't check for updates" : "✓  You have the latest version");
            }});
        }}).start();
    }

    void offerUpdate(final String url) {
        if (openDialog() != null) return;
        final FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0xB3000000);
        scrim.setClickable(true);
        scrim.setTag("dialog");
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(36), dp(30), dp(36), dp(30));
        card.setBackground(rounded(CARD, 22));
        card.addView(text("⇩  Update available", 24, TEXT, true));
        TextView m = text("A newer version of " + APP_NAME + " is ready. It installs over this one and keeps you signed in.", 16, DIM, false);
        m.setMaxWidth(dp(480));
        m.setPadding(0, dp(10), 0, dp(22));
        card.addView(m);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.setMargins(dp(12), 0, 0, 0);
        row.addView(button("Later", new Runnable() { public void run() { root.removeView(scrim); restoreFocus(); } }), bp);
        TextView install = button("Install now", new Runnable() { public void run() { root.removeView(scrim); restoreFocus(); downloadUpdate(url); } });
        row.addView(install, bp);
        card.addView(row);
        scrim.addView(card, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(scrim, match());
        updateFocus();
        install.requestFocus();
    }

    File updateFile() {
        File dir = getExternalFilesDir(null);
        if (dir == null) dir = getCacheDir();
        return new File(dir, "update.apk");
    }

    void downloadUpdate(final String url) {
        loadBar.start();
        showHud("Downloading update…");
        new Thread(new Runnable() { public void run() {
            boolean ok = false;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000); c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "sitewrap-app");
                int total = c.getContentLength();
                InputStream in = c.getInputStream();
                File f = updateFile();
                OutputStream out = new FileOutputStream(f);
                byte[] buf = new byte[16384]; int n; long got = 0;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n); got += n;
                    if (total > 0) { final int pct = (int) (got * 100 / total); hnd.post(new Runnable() { public void run() { loadBar.progress(pct); } }); }
                }
                out.close(); in.close(); c.disconnect();
                f.setReadable(true, false);
                ok = got > 0;
            } catch (Exception e) { }
            final boolean done = ok;
            hnd.post(new Runnable() { public void run() {
                loadBar.finish();
                if (done) installUpdate(); else showHud("Update download failed");
            }});
        }}).start();
    }

    void installUpdate() {
        if (Build.VERSION.SDK_INT >= 26) {
            boolean can = true;
            try { can = (Boolean) getPackageManager().getClass().getMethod("canRequestPackageInstalls").invoke(getPackageManager()); } catch (Exception e) { }
            if (!can) {
                showHud("Allow " + APP_NAME + " to install apps, then press Back");
                try {
                    startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + getPackageName())));
                } catch (Exception e) { }
                pendingInstall = true;
                return;
            }
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        Uri u = Build.VERSION.SDK_INT >= 24
                ? Uri.parse("content://" + getPackageName() + ".apk/update.apk")
                : Uri.fromFile(updateFile());
        i.setDataAndType(u, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch (Exception e) { showHud("Couldn't open the installer"); }
    }

    boolean pendingInstall = false;
    @Override protected void onRestart() {
        super.onRestart();
        if (pendingInstall) { pendingInstall = false; hnd.postDelayed(new Runnable() { public void run() { installUpdate(); } }, 500); }
    }

    static String readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }

    // Serves the downloaded update to the system installer (Android 7+ does not accept file:// links).
    public static class ApkProvider extends ContentProvider {
        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }
        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            File dir = getContext().getExternalFilesDir(null);
            if (dir == null) dir = getContext().getCacheDir();
            return ParcelFileDescriptor.open(new File(dir, "update.apk"), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
            android.database.MatrixCursor c = new android.database.MatrixCursor(new String[]{"_display_name", "_size"});
            File dir = getContext().getExternalFilesDir(null);
            if (dir == null) dir = getContext().getCacheDir();
            File f = new File(dir, "update.apk");
            c.addRow(new Object[]{"update.apk", f.length()});
            return c;
        }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }
}
