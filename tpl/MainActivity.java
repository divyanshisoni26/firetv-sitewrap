package com.sitewrap.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.media.AudioManager;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;

public class MainActivity extends Activity {
    static final String START_URL = "@URL@";
    // 1 = start in mouse-cursor mode, 0 = start in native D-pad mode (for sites built for TVs)
    static final boolean CURSOR_DEFAULT = @CURSOR@;
    static final String UA = "Mozilla/5.0 (Linux; Android 11; AFTKRT) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 @UAEXTRA@";

    static final boolean ALLOW_URL_BAR = @URLBAR@;
    void askUrl() {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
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
        in.setOnEditorActionListener(new android.widget.TextView.OnEditorActionListener() {
            public boolean onEditorAction(android.widget.TextView v, int a, KeyEvent ev) {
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
        else if (t.indexOf(' ') < 0 && t.indexOf('.') > 0) u = "https://" + t;
        else u = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t);
        web.loadUrl(u);
    }

    boolean inFs = false;
    void runVideoJs(String js) {
        web.evaluateJavascript("(function(){var a=document.querySelectorAll('video'),v=null;for(var i=0;i<a.length;i++){if(!a[i].paused){v=a[i];break;}}if(!v)v=a[0];if(!v)return;try{" + js + "}catch(e){}})()", null);
    }
    void toggleCursor() {
        cursorMode = !cursorMode;
        cursor.invalidate();
        Toast.makeText(this, cursorMode ? "Cursor mode" : "D-pad mode", Toast.LENGTH_SHORT).show();
    }
    void showMenu() {
        new AlertDialog.Builder(this).setTitle("Menu")
            .setItems(new String[]{"Enter address / search", "Switch cursor / D-pad mode", "Reload page"}, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int i) {
                    if (i == 0) askUrl(); else if (i == 1) toggleCursor(); else web.reload();
                }
            }).show();
    }
    FsClient fsClient;
    boolean menuLong = false, videoPlaying = false, playerMode = true;
    android.os.Handler hnd = new android.os.Handler();
    void runOnVideo(String js) {
        web.evaluateJavascript("(function(){var a=document.querySelectorAll('video'),v=null;for(var i=0;i<a.length;i++){if(!a[i].paused){v=a[i];break;}}if(!v)v=a[0];if(!v)return;try{" + js + "}catch(e){}})()", null);
    }
    Runnable poll = new Runnable() { public void run() {
        web.evaluateJavascript("(function(){var a=document.querySelectorAll('video');for(var i=0;i<a.length;i++){if(!a[i].paused&&!a[i].ended)return true;}return false;})()", new android.webkit.ValueCallback<String>() {
            public void onReceiveValue(String r) { videoPlaying = "true".equals(r); }
        });
        hnd.postDelayed(poll, 800);
    }};

    static final String FOCUS_JS = "(function(){try{if(!document.getElementById('sw-st')){var st=document.createElement('style');st.id='sw-st';st.textContent='[data-sw]:focus{outline:4px solid #3ea6ff!important;outline-offset:2px!important}';(document.head||document.documentElement).appendChild(st);}"
        + "window.__sw=window.__sw||new WeakSet();var r=document.querySelectorAll('[onclick],[role=button],[role=link],[role=tab],[role=menuitem]');for(var i=0;i<r.length;i++){var e=r[i];if(e.tabIndex<0){e.setAttribute('tabindex','0');e.setAttribute('data-sw','1');}}"
        + "var els=document.querySelectorAll('div,span,li,img,svg,i,p,label,section');var n=0;for(var j=0;j<els.length&&n<1500;j++){var x=els[j];if(window.__sw.has(x))continue;window.__sw.add(x);n++;if(x.tabIndex>=0)continue;if(x.closest('a,button,[data-sw]'))continue;if(getComputedStyle(x).cursor==='pointer'){x.setAttribute('tabindex','0');x.setAttribute('data-sw','1');}}}catch(e){}})()";
    Runnable focusPoll = new Runnable() { public void run() {
        web.evaluateJavascript(FOCUS_JS, null);
        hnd.postDelayed(focusPoll, 2500);
    }};

    WebView web;
    CursorView cursor;
    boolean cursorMode = CURSOR_DEFAULT;
    float cx, cy;
    long holdStart;
    FrameLayout root;

    class CursorView extends View {
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        web.setWebViewClient(new WebViewClient());
        fsClient = new FsClient(); web.setWebChromeClient(fsClient);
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
        if (ALLOW_URL_BAR) { hnd.postDelayed(poll, 1500); hnd.postDelayed(focusPoll, 2000); }
        Toast.makeText(this, (ALLOW_URL_BAR ? "Build @STAMP@ | HOLD MENU: address bar | MENU: cursor mode" : "Build @STAMP@ | MENU: cursor/D-pad mode"), Toast.LENGTH_LONG).show();
    }

    // Fullscreen video support
    class FsClient extends WebChromeClient {
        View custom; CustomViewCallback cb;
        @Override public void onShowCustomView(View v, CustomViewCallback c) {
            custom = v; cb = c; inFs = true;
            root.addView(v, new FrameLayout.LayoutParams(-1, -1));
            web.setVisibility(View.GONE); cursor.setVisibility(View.GONE);
        }
        @Override public void onHideCustomView() {
            if (custom == null) return;
            root.removeView(custom); custom = null; inFs = false;
            web.setVisibility(View.VISIBLE); cursor.setVisibility(View.VISIBLE);
            if (cb != null) cb.onCustomViewHidden();
        }
    }

    void smartBack() {
        if (inFs) { fsClient.onHideCustomView(); return; }
        web.evaluateJavascript("(function(){var d=document;if(d.fullscreenElement||d.webkitFullscreenElement){(d.exitFullscreen||d.webkitExitFullscreen).call(d);return 'fs';}return 'no';})()", new android.webkit.ValueCallback<String>() {
            public void onReceiveValue(String r) {
                if (r != null && r.contains("fs")) return;
                if (web.canGoBack()) web.goBack(); else finish();
            }
        });
    }

    void tap(float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent u = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        web.dispatchTouchEvent(d); web.dispatchTouchEvent(u);
        d.recycle(); u.recycle();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_MENU) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 1) {
                menuLong = true;
                if (ALLOW_URL_BAR) askUrl();
            } else if (e.getAction() == KeyEvent.ACTION_UP) {
                if (!menuLong) {
                    String msg;
                    if (!ALLOW_URL_BAR) { cursorMode = !cursorMode; msg = cursorMode ? "Cursor mode" : "D-pad mode"; }
                    else if (!cursorMode && playerMode) { playerMode = false; msg = "Navigate mode: arrows move between buttons"; }
                    else if (!cursorMode) { cursorMode = true; msg = "Cursor mode: arrows move a dot"; }
                    else { cursorMode = false; playerMode = true; msg = "Player mode: arrows seek / volume while a video plays"; }
                    cursor.invalidate();
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                }
                menuLong = false;
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                int dir = k == KeyEvent.KEYCODE_VOLUME_UP ? android.media.AudioManager.ADJUST_RAISE
                        : k == KeyEvent.KEYCODE_VOLUME_DOWN ? android.media.AudioManager.ADJUST_LOWER
                        : android.media.AudioManager.ADJUST_TOGGLE_MUTE;
                am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, dir, android.media.AudioManager.FLAG_SHOW_UI);
            }
            return true;
        }
        String js = null;
        switch (k) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: js = "if(v.paused)v.play();else v.pause();"; break;
            case KeyEvent.KEYCODE_MEDIA_PLAY: js = "v.play();"; break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: js = "v.pause();"; break;
            case KeyEvent.KEYCODE_MEDIA_STOP: js = "v.pause();"; break;
            case KeyEvent.KEYCODE_MEDIA_REWIND: if (!cursorMode) js = "v.currentTime=Math.max(0,v.currentTime-10);"; break;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: if (!cursorMode) js = "v.currentTime=v.currentTime+10;"; break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: js = "v.currentTime=0;"; break;
            case KeyEvent.KEYCODE_MEDIA_NEXT: js = "v.currentTime=Math.max(0,v.duration-1);"; break;
        }
        if (js != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                final boolean isToggle = k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
                web.evaluateJavascript("(function(){var a=document.querySelectorAll('video'),v=null;for(var i=0;i<a.length;i++){if(!a[i].paused){v=a[i];break;}}if(!v)v=a[0];if(!v)return 'none';try{" + js + "}catch(e){}return 'ok';})()", new android.webkit.ValueCallback<String>() {
                    public void onReceiveValue(String r) { if (isToggle && r != null && r.contains("none")) tap(root.getWidth() / 2f, root.getHeight() / 2f); }
                });
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                if (inFs) { fsClient.onHideCustomView(); return true; }
                if (web.canGoBack()) web.goBack();
                else finish();
            }
            return true;
        }
        if (!cursorMode && ALLOW_URL_BAR && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                web.evaluateJavascript("(function(){var f=document.activeElement;if(f&&f!==document.body&&f!==document.documentElement){var t=(f.tagName||'').toUpperCase();if(t==='INPUT'||t==='TEXTAREA'||t==='SELECT'||f.isContentEditable)return 'pass';f.click();return 'clicked';}var a=document.querySelectorAll('video'),v=null;for(var i=0;i<a.length;i++){if(!a[i].paused){v=a[i];break;}}if(!v)v=a[0];if(!v)return 'pass';if(v.paused)v.play();else v.pause();return 'toggled';})()", new android.webkit.ValueCallback<String>() {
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
        if (!cursorMode && ALLOW_URL_BAR && playerMode && videoPlaying) {
            // TV-style player controls while a video is playing
            String pj = null; int vol = 0;
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_LEFT: pj = "v.currentTime=Math.max(0,v.currentTime-10);"; break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: pj = "v.currentTime=v.currentTime+10;"; break;
            }
            if (pj != null || vol != 0) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) {
                    if (pj != null) runOnVideo(pj);
                    else ((android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE)).adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, vol, android.media.AudioManager.FLAG_SHOW_UI);
                }
                return true;
            }
        }
        if (!cursorMode) return super.dispatchKeyEvent(e);

        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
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

    @Override protected void onPause() { super.onPause();
        if (ALLOW_URL_BAR) { String u = web.getUrl(); if (u != null && u.startsWith("http")) getSharedPreferences("sw", MODE_PRIVATE).edit().putString("last", u).commit(); } CookieManager.getInstance().flush(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }
}
