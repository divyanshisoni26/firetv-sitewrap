package com.sitewrap.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    static final String START_URL = "@URL@";
    // true = start in mouse-cursor mode, false = start in native D-pad mode (for sites built for TVs)
    static final boolean CURSOR_DEFAULT = @CURSOR@;
    // Browser build: address bar (hold Menu), remembers last page, focus helpers and player keys
    static final boolean ALLOW_URL_BAR = @URLBAR@;
    static final String UA = "Mozilla/5.0 (Linux; Android 11; AFTKRT) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    // Picks the playing <video> (or the first one) as `v`, runs the given code, returns 'none' or 'ok'.
    static String onVideo(String js) {
        return "(function(){var a=document.querySelectorAll('video'),v=null;for(var i=0;i<a.length;i++){if(!a[i].paused){v=a[i];break;}}if(!v)v=a[0];if(!v)return 'none';try{" + js + "}catch(e){}return 'ok';})()";
    }

    static final String PLAYING_JS = "(function(){var a=document.querySelectorAll('video');for(var i=0;i<a.length;i++){if(!a[i].paused&&!a[i].ended)return true;}return false;})()";

    // Makes elements that only look clickable focusable with the D-pad, and outlines them when focused.
    static final String FOCUS_JS = "(function(){try{if(!document.getElementById('sw-st')){var st=document.createElement('style');st.id='sw-st';st.textContent='[data-sw]:focus{outline:4px solid #3ea6ff!important;outline-offset:2px!important}';(document.head||document.documentElement).appendChild(st);}"
        + "window.__sw=window.__sw||new WeakSet();var r=document.querySelectorAll('[onclick],[role=button],[role=link],[role=tab],[role=menuitem]');for(var i=0;i<r.length;i++){var e=r[i];if(e.tabIndex<0){e.setAttribute('tabindex','0');e.setAttribute('data-sw','1');}}"
        + "var els=document.querySelectorAll('div,span,li,img,svg,i,p,label,section');var n=0;for(var j=0;j<els.length&&n<1500;j++){var x=els[j];if(window.__sw.has(x))continue;window.__sw.add(x);n++;if(x.tabIndex>=0)continue;if(x.closest('a,button,[data-sw]'))continue;if(getComputedStyle(x).cursor==='pointer'){x.setAttribute('tabindex','0');x.setAttribute('data-sw','1');}}}catch(e){}})()";

    // Centre: click the focused element, else toggle the video, else 'pass' (send a real key).
    static final String CENTER_JS = "(function(){var f=document.activeElement;if(f&&f!==document.body&&f!==document.documentElement){var t=(f.tagName||'').toUpperCase();if(t==='INPUT'||t==='TEXTAREA'||t==='SELECT'||f.isContentEditable)return 'pass';f.click();return 'clicked';}var a=document.querySelectorAll('video'),v=null;for(var i=0;i<a.length;i++){if(!a[i].paused){v=a[i];break;}}if(!v)v=a[0];if(!v)return 'pass';if(v.paused)v.play();else v.pause();return 'toggled';})()";

    WebView web;
    CursorView cursor;
    FrameLayout root;
    FsClient fsClient;
    final Handler hnd = new Handler();
    boolean cursorMode = CURSOR_DEFAULT;
    boolean inFs = false, menuLong = false, videoPlaying = false, playerMode = true;
    float cx, cy;

    final Runnable playingPoll = new Runnable() { public void run() {
        web.evaluateJavascript(PLAYING_JS, new ValueCallback<String>() {
            public void onReceiveValue(String r) { videoPlaying = "true".equals(r); }
        });
        hnd.postDelayed(this, 800);
    }};
    final Runnable focusPoll = new Runnable() { public void run() {
        web.evaluateJavascript(FOCUS_JS, null);
        hnd.postDelayed(this, 2500);
    }};

    class CursorView extends View {
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        CursorView(Context c) {
            super(c);
            fill.setColor(Color.WHITE);
            ring.setColor(Color.BLACK);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(4);
        }
        @Override protected void onDraw(Canvas c) {
            if (!cursorMode) return;
            c.drawCircle(cx, cy, 16, fill);
            c.drawCircle(cx, cy, 16, ring);
        }
    }

    // Fullscreen video support
    class FsClient extends WebChromeClient {
        View custom; CustomViewCallback cb;
        @Override public void onShowCustomView(View v, CustomViewCallback c) {
            if (custom != null) { c.onCustomViewHidden(); return; }
            custom = v; cb = c; inFs = true;
            root.addView(v, new FrameLayout.LayoutParams(-1, -1));
            web.setVisibility(View.GONE); cursor.setVisibility(View.GONE);
        }
        @Override public void onHideCustomView() {
            if (custom == null) return;
            root.removeView(custom); custom = null; inFs = false;
            web.setVisibility(View.VISIBLE); cursor.setVisibility(View.VISIBLE);
            if (cb != null) cb.onCustomViewHidden();
            cb = null;
            web.requestFocus();
        }
    }

    // Keep web pages in the app; hand other schemes (intent:, market:, tel:, ...) to Android.
    class Client extends WebViewClient {
        @SuppressWarnings("deprecation")
        @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
            if (url == null || url.startsWith("http://") || url.startsWith("https://") || url.startsWith("about:")
                    || url.startsWith("data:") || url.startsWith("blob:") || url.startsWith("javascript:")) return false;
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
                    if (fb != null && (fb.startsWith("http://") || fb.startsWith("https://"))) v.loadUrl(fb);
                    else Toast.makeText(MainActivity.this, "No app can open this link", Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "Cannot open this link", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(UA);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new Client());
        fsClient = new FsClient();
        web.setWebChromeClient(fsClient);
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        cursor = new CursorView(this);
        root.addView(cursor, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        web.requestFocus();
        root.post(new Runnable() { public void run() {
            cx = root.getWidth() / 2f; cy = root.getHeight() / 2f; cursor.invalidate();
        }});
        String start = START_URL;
        if (ALLOW_URL_BAR) {
            String last = getSharedPreferences("sw", MODE_PRIVATE).getString("last", null);
            if (last != null && last.length() > 0) start = last;
        }
        web.loadUrl(start);
        Toast.makeText(this, ALLOW_URL_BAR ? "Hold MENU: address bar  |  MENU: change remote mode" : "MENU: switch cursor / D-pad mode", Toast.LENGTH_LONG).show();
    }

    void askUrl() {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        in.setImeOptions(EditorInfo.IME_ACTION_GO);
        String cur = web.getUrl();
        in.setText(cur == null ? "" : cur);
        in.selectAll();
        final AlertDialog d = new AlertDialog.Builder(this)
            .setTitle("Go to address or search")
            .setView(in)
            .setPositiveButton("Go", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface x, int w) { go(in.getText().toString()); }
            })
            .setNegativeButton("Cancel", null)
            .create();
        in.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int a, KeyEvent ev) {
                go(in.getText().toString()); d.dismiss(); return true;
            }
        });
        d.show();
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
        web.loadUrl(u);
    }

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

    // Menu (short press) cycles modes. Plain build: D-pad <-> cursor. Browser build: player -> navigate -> cursor.
    void nextMode() {
        String msg;
        if (!ALLOW_URL_BAR) { cursorMode = !cursorMode; msg = cursorMode ? "Cursor mode" : "D-pad mode"; }
        else if (!cursorMode && playerMode) { playerMode = false; msg = "Navigate mode: arrows move between buttons"; }
        else if (!cursorMode) { cursorMode = true; msg = "Cursor mode: arrows move a dot"; }
        else { cursorMode = false; playerMode = true; msg = "Player mode: Left / Right skip 10 s while a video plays"; }
        cursor.invalidate();
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        final int k = e.getKeyCode();
        final boolean down = e.getAction() == KeyEvent.ACTION_DOWN;

        if (k == KeyEvent.KEYCODE_MENU) {
            if (down && e.getRepeatCount() == 1) {
                menuLong = true;
                if (ALLOW_URL_BAR) askUrl();
            } else if (e.getAction() == KeyEvent.ACTION_UP) {
                if (!menuLong) nextMode();
                menuLong = false;
            }
            return true;
        }

        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (down) adjustVolume(k == KeyEvent.KEYCODE_VOLUME_UP ? AudioManager.ADJUST_RAISE
                    : k == KeyEvent.KEYCODE_VOLUME_DOWN ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_TOGGLE_MUTE);
            return true;
        }

        String js = null;
        switch (k) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: js = "if(v.paused)v.play();else v.pause();"; break;
            case KeyEvent.KEYCODE_MEDIA_PLAY: js = "v.play();"; break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_STOP: js = "v.pause();"; break;
            case KeyEvent.KEYCODE_MEDIA_REWIND: if (!cursorMode) js = "v.currentTime=Math.max(0,v.currentTime-10);"; break;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: if (!cursorMode) js = "v.currentTime=v.currentTime+10;"; break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: js = "v.currentTime=0;"; break;
            case KeyEvent.KEYCODE_MEDIA_NEXT: js = "if(isFinite(v.duration))v.currentTime=Math.max(0,v.duration-1);"; break;
        }
        if (js != null) {
            // Holding Rewind / Fast-forward keeps skipping; other media keys act once per press.
            boolean repeats = k == KeyEvent.KEYCODE_MEDIA_REWIND || k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
            if (down && (repeats || e.getRepeatCount() == 0)) {
                final boolean isToggle = k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
                web.evaluateJavascript(onVideo(js), new ValueCallback<String>() {
                    // No <video> found: tap the middle of the screen, which starts most players.
                    public void onReceiveValue(String r) { if (isToggle && r != null && r.contains("none")) tap(root.getWidth() / 2f, root.getHeight() / 2f); }
                });
            }
            return true;
        }

        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (down && e.getRepeatCount() == 0) {
                if (inFs) fsClient.onHideCustomView();
                else if (web.canGoBack()) web.goBack();
                else finish();
            }
            return true;
        }

        if (!cursorMode && ALLOW_URL_BAR && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) {
            if (down && e.getRepeatCount() == 0) {
                web.evaluateJavascript(CENTER_JS, new ValueCallback<String>() {
                    public void onReceiveValue(String r) {
                        if (r != null && (r.contains("toggled") || r.contains("clicked"))) return;
                        long t = SystemClock.uptimeMillis();
                        web.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0));
                        web.dispatchKeyEvent(new KeyEvent(t, t + 40, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0));
                    }
                });
            }
            return true;
        }

        // Browser build, player mode: Left / Right skip while a video is playing.
        if (!cursorMode && ALLOW_URL_BAR && playerMode && videoPlaying
                && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (down) web.evaluateJavascript(onVideo(k == KeyEvent.KEYCODE_DPAD_LEFT
                    ? "v.currentTime=Math.max(0,v.currentTime-10);" : "v.currentTime=v.currentTime+10;"), null);
            return true;
        }

        if (!cursorMode) return super.dispatchKeyEvent(e);

        float step = 18 + Math.min(e.getRepeatCount(), 20) * 4;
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
                if (cx < 0) { cx = 0; web.scrollBy(-60, 0); }
                if (cx > w - 1) { cx = w - 1; web.scrollBy(60, 0); }
                if (cy < 0) { cy = 0; web.scrollBy(0, -80); }
                if (cy > h - 1) { cy = h - 1; web.scrollBy(0, 80); }
                cursor.invalidate();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (down && e.getRepeatCount() == 0) tap(cx, cy);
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

    @Override protected void onPause() {
        super.onPause();
        hnd.removeCallbacks(playingPoll);
        hnd.removeCallbacks(focusPoll);
        if (ALLOW_URL_BAR) {
            String u = web.getUrl();
            if (u != null && (u.startsWith("http://") || u.startsWith("https://")))
                getSharedPreferences("sw", MODE_PRIVATE).edit().putString("last", u).apply();
        }
        CookieManager.getInstance().flush();
        web.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        if (ALLOW_URL_BAR) {
            hnd.removeCallbacks(playingPoll);
            hnd.removeCallbacks(focusPoll);
            hnd.postDelayed(playingPoll, 1500);
            hnd.postDelayed(focusPoll, 2000);
        }
    }

    @Override protected void onDestroy() {
        hnd.removeCallbacksAndMessages(null);
        if (fsClient != null) fsClient.onHideCustomView();
        root.removeView(web);
        web.destroy();
        super.onDestroy();
    }
}
