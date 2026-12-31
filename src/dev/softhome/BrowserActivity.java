package dev.softhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.net.http.SslError;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * A web browser for a remote. The arrows steer a pointer, OK clicks, Back is the previous page and the
 * options button closes the tab. Pushing the pointer up past the top of the page, or holding OK, opens a
 * bar with the address and a few buttons.
 *
 * It uses the stick's own web engine, and runs in a process of its own: a page that crashes or eats the
 * memory doesn't take the Home button with it, and closing the last tab gives all of it back.
 */
public class BrowserActivity extends Activity {
    private static final int MOST = 3;                       // tabs; more than that don't fit in memory
    private static final long HOLD = 550, IDLE = 3500;
    /** DuckDuckGo's page without scripts. The stick shows it in two or three seconds, and the usual one in eight. */
    private static final String SEARCH = "https://html.duckduckgo.com/html/?q=";
    /**
     * Run on that page. Now and then it wants a puzzle solved first, and then the usual page takes its place. Its own
     * search box sends the words in a way that Back can't return to, so it is told to put them in the address.
     */
    private static final String RESULTS = "(function(d){if(d.querySelector('[action*=anomaly]')){d.body.innerHTML='';"
            + "location.replace('https://duckduckgo.com/?q='+encodeURIComponent(new URLSearchParams(location.search).get('q')))}"
            + "else[].forEach.call(d.forms,function(f){f.method='get'})})(document)";
    /**
     * Run on every page. The TV's keyboard has no Enter, only a button that goes on to the next field. In a search
     * box nobody wants that, so there the button searches.
     */
    private static final String BOXES = "addEventListener('focusin',function(e){var i=e.target;"
            + "if(i.tagName=='INPUT'&&(i.type=='search'||[i.name,i.id,i.placeholder].some(function(s){"
            + "return/^[qsk]$|search|query|keyword/i.test(s)})))i.enterKeyHint='search'},true)";

    /** One open page. */
    private final class Tab {
        WebView view;
        volatile String site = "";     // the host it shows; read by the engine's own threads
        String asked = "";             // the bookmark it was opened for
        boolean loading;
        boolean clicked;               // someone has clicked on this page
        boolean going;                 // it is on its way to another one, and what comes now are redirects
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Tab> tabs = new ArrayList<>();       // the last one is in front
    private final Pointer pointer = new Pointer();
    private float px = 1;                                    // real pixels for each of the 1920
    private FrameLayout root, pages;
    private View arrow, progress, full;
    private WebChromeClient.CustomViewCallback fullDone;
    private LinearLayout bar;
    private EditText address;
    private TextView toast, adsButton;
    private SharedPreferences prefs;
    private volatile Blocker blocker = new Blocker(new byte[0]);
    private volatile boolean blocking = true;
    private volatile String allowed = "";                    // an address someone asked for by name is never an ad
    private String waiting;                                  // the pop-up that was blocked last
    private long blockedAt;
    private boolean okDown, okHeld, reaching, typing;
    private long lastFrame, lastHover;
    private boolean ticking;

    private final Runnable hold = new Runnable() {
        @Override
        public void run() {
            okHeld = true;
            showBar();
        }
    };
    private final Runnable reach = new Runnable() {
        @Override
        public void run() {
            main.removeCallbacks(this);
            if (reaching && pointer.y == 0) showBar();
            reaching = false;
        }
    };
    private final Runnable hideToast = new Runnable() {
        @Override
        public void run() {
            waiting = null;
            toast.animate().alpha(0).setDuration(250);
        }
    };
    private final Runnable hideArrow = new Runnable() {
        @Override
        public void run() {
            arrow.animate().alpha(0).setDuration(400);
        }
    };
    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long nanos) {
            tick(nanos / 1000000);
        }
    };

    // ---- opening and closing

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        prefs = getSharedPreferences("browser", 0);
        blocking = prefs.getBoolean("blocking", true);
        px = getResources().getDisplayMetrics().widthPixels / 1920f;
        DroidPen.fonts(getAssets());
        blocker = new Blocker(read("ads.bin"));
        CookieManager.getInstance().setAcceptCookie(true);
        build();
        open(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        open(i);
    }

    private boolean told;

    private void open(Intent i) {
        String url = i.getDataString();
        if (url == null) {
            if (tabs.isEmpty()) newTab();
            showBar();
            type();
            return;
        }
        for (Tab t : tabs) {                                 // it is open already, so go back to it
            if (!t.asked.equals(url)) continue;
            tabs.remove(t);
            tabs.add(t);
            front();
            return;
        }
        newTab();
        top().asked = url;
        go(url);
    }

    /** Goes to an address the person chose. */
    private void go(String url) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return;
        allowed = Links.host(url);
        top().site = Links.host(url);
        top().clicked = false;
        top().view.loadUrl(url);
        hideBar();
        if (told) return;                                    // the buttons are explained each time the browser opens
        told = true;
        say("OK clicks   ·   Back is the previous page   ·   ☰ closes the tab   ·   Push the cursor up past the top to search", 9000);
    }

    private Tab top() {
        return tabs.get(tabs.size() - 1);
    }

    private void newTab() {
        if (tabs.size() >= MOST) drop(tabs.get(0));
        Tab t = new Tab();
        t.view = web(t);
        tabs.add(t);
        pages.addView(t.view, new FrameLayout.LayoutParams(-1, -1));
        front();
    }

    /** Shows the last tab and puts the others to sleep. */
    private void front() {
        leaveFull();
        for (Tab t : tabs) {
            boolean on = t == top();
            t.view.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            if (on) t.view.onResume();
            else t.view.onPause();
        }
        top().view.requestFocus();
        progress.setScaleX(0);
    }

    private void drop(Tab t) {
        tabs.remove(t);
        pages.removeView(t.view);
        t.view.stopLoading();
        t.view.destroy();
    }

    private void closeTab() {
        leaveFull();
        hideBar();
        waiting = null;
        if (tabs.size() <= 1) {
            leave();
            return;
        }
        drop(top());
        front();
        say("Tab closed", 1500);
    }

    /** Back to Soft Home. */
    private void leave() {
        startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        finish();
    }

    @Override
    protected void onPause() {
        super.onPause();
        pointer.stop();
        keyboard().hideSoftInputFromWindow(address.getWindowToken(), 0);
        if (!tabs.isEmpty()) top().view.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!tabs.isEmpty()) top().view.onResume();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        while (!tabs.isEmpty()) drop(top());
        if (!isFinishing()) return;
        // The engine keeps its memory for as long as its process lives, and this process has nothing else in it.
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                Process.killProcess(Process.myPid());
            }
        }, 400);
    }

    private byte[] read(String asset) {
        try {
            InputStream in = getAssets().open(asset);
            ByteArrayOutputStream out = new ByteArrayOutputStream(500000);
            byte[] part = new byte[16384];
            for (int n; (n = in.read(part)) > 0; ) out.write(part, 0, n);
            in.close();
            return out.toByteArray();
        } catch (IOException e) {
            Log.w("SoftHome", asset, e);
            return new byte[0];
        }
    }

    // ---- the remote

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int key = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        if (key == KeyEvent.KEYCODE_MENU) {
            if (first) closeTab();
            return true;
        }
        if (key == KeyEvent.KEYCODE_BACK) {
            if (first) back();
            return true;
        }
        if (bar.getVisibility() == View.VISIBLE) {
            if (okHeld && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER)) {      // still the press that opened it
                if (!down) okHeld = okDown = false;
                return true;
            }
            if (first && key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (!top().site.isEmpty()) hideBar();        // before the first page there is nothing under it
                return true;
            }
            if (down && key == KeyEvent.KEYCODE_DPAD_RIGHT && address.isFocused()) {      // to the buttons, not through the text
                bar.getChildAt(1).requestFocus();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return steer(-1, 0, down);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return steer(1, 0, down);
            case KeyEvent.KEYCODE_DPAD_UP:
                return steer(0, -1, down);
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return steer(0, 1, down);
            case KeyEvent.KEYCODE_DPAD_CENTER:
                if (first) {
                    okDown = true;
                    okHeld = false;
                    wake();
                    main.postDelayed(hold, HOLD);
                } else if (!down) {
                    main.removeCallbacks(hold);
                    if (okDown && !okHeld) click();
                    okDown = okHeld = false;
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (first) play();
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (first) jump(-1);
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (first) jump(1);
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    private void back() {
        if (full != null) leaveFull();
        else if (bar.getVisibility() == View.VISIBLE && !top().site.isEmpty()) hideBar();
        else if (top().view.canGoBack()) top().view.goBack();
        else closeTab();
    }

    private boolean steer(int dx, int dy, boolean down) {
        if (down) pointer.press(dx, dy);
        else pointer.release(dx, dy);
        wake();
        if (!ticking && pointer.moving()) {
            ticking = true;
            lastFrame = 0;
            Choreographer.getInstance().postFrameCallback(frame);
        }
        return true;
    }

    /** One frame of the pointer's movement. */
    private void tick(long now) {
        pointer.step(lastFrame == 0 ? 16 : now - lastFrame);
        lastFrame = now;
        arrow.setTranslationX(pointer.x * px);
        arrow.setTranslationY(pointer.y * px);
        if (pointer.scrollX != 0 || pointer.scrollY != 0) scroll(pointer.scrollX, pointer.scrollY);
        if (pointer.past(full == null && top().view.getScrollY() <= 0)) reach();
        boolean more = pointer.moving();
        // Menus that open under a pointer need to know where it is, though not sixty times a second.
        if (!more || now - lastHover > 70) {
            lastHover = now;
            mouse(MotionEvent.ACTION_HOVER_MOVE, 0, 0);
        }
        if (more) Choreographer.getInstance().postFrameCallback(frame);
        else ticking = false;
    }

    /**
     * The pointer is pushed past the top, so the address bar comes. A box inside the page may still have some way
     * to go up, and only the page knows that. One that is too busy to answer isn't waited for.
     */
    private void reach() {
        reaching = true;
        main.postDelayed(reach, 250);
        top().view.evaluateJavascript("(function(e){for(;e;e=e.parentElement)if(e.scrollTop>0)return 0;return 1})"
                + "(document.elementFromPoint(innerWidth*" + pointer.x / Pointer.W + ",1))", new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String top) {
                if ("0".equals(top)) {
                    reaching = false;
                    pointer.yielded();
                }
                reach.run();
            }
        });
    }

    private void wake() {
        main.removeCallbacks(hideArrow);
        arrow.animate().cancel();
        arrow.setAlpha(1);
        main.postDelayed(hideArrow, IDLE);
    }

    /** What is under the pointer: the page, or a video that fills the screen. */
    private View target() {
        return full != null ? full : top().view;
    }

    private MotionEvent event(int action, int source, int tool, long began, float h, float v) {
        MotionEvent.PointerProperties who = new MotionEvent.PointerProperties();
        who.id = 0;
        who.toolType = tool;
        MotionEvent.PointerCoords at = new MotionEvent.PointerCoords();
        at.x = pointer.x * px;
        at.y = pointer.y * px;
        at.pressure = 1;
        at.size = 1;
        at.setAxisValue(MotionEvent.AXIS_HSCROLL, h);
        at.setAxisValue(MotionEvent.AXIS_VSCROLL, v);
        return MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, 1, new MotionEvent.PointerProperties[]{who},
                new MotionEvent.PointerCoords[]{at}, 0, 0, 1, 1, 0, 0, source, 0);
    }

    private void mouse(int action, float h, float v) {
        MotionEvent e = event(action, InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE, SystemClock.uptimeMillis(), h, v);
        target().dispatchGenericMotionEvent(e);
        e.recycle();
    }

    private void click() {
        final long began = SystemClock.uptimeMillis();
        final View on = target();
        top().clicked = true;
        top().going = false;
        MotionEvent e = event(MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER, began, 0, 0);
        on.dispatchTouchEvent(e);
        e.recycle();
        arrow.animate().scaleX(0.8f).scaleY(0.8f).setDuration(60).withEndAction(new Runnable() {
            @Override
            public void run() {
                MotionEvent e = event(MotionEvent.ACTION_UP, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER, began, 0, 0);
                on.dispatchTouchEvent(e);
                e.recycle();
                arrow.animate().scaleX(1).scaleY(1).setDuration(90);
            }
        });
    }

    /** Scrolls whatever is under the pointer, as the wheel of a mouse does, so that boxes inside a page scroll too. */
    private void scroll(float x, float y) {
        float notch = 64 * getResources().getDisplayMetrics().density / px;
        mouse(MotionEvent.ACTION_SCROLL, x / notch, -y / notch);
    }

    /** Play is also the way to say yes to a pop-up that was blocked. */
    private void play() {
        if (waiting != null) {
            String url = waiting;
            main.removeCallbacks(hideToast);
            hideToast.run();
            newTab();
            go(url);
            return;
        }
        video("v.paused?v.play():v.pause()", KeyEvent.KEYCODE_SPACE);
    }

    /** The rewind and forward buttons: a screenful of the page, or ten seconds of a video that fills the screen. */
    private void jump(int way) {
        if (full != null) video("v.currentTime+=" + 10 * way, way < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
        else scroll(0, way * 800);
    }

    private static void press(View on, int key) {
        on.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        on.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    /** Tells the page's video to do something. A player from another website can't be reached, but it knows its own keys. */
    private void video(String what, final int key) {
        final WebView w = top().view;
        w.evaluateJavascript("(function(){function f(d){var a=[].slice.call(d.querySelectorAll('video')).filter(function(v){return v.readyState>0});"
                + "a.sort(function(p,q){return q.clientWidth-p.clientWidth});if(a.length)return a[0];"
                + "var s=d.querySelectorAll('iframe');for(var i=0;i<s.length;i++){try{var v=f(s[i].contentDocument);if(v)return v}catch(e){}}return null}"
                + "var v=f(document);if(!v)return 0;" + what + ";return 1})()", new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String done) {
                if ("1".equals(done)) return;
                press(w, key);
            }
        });
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has && typing && bar.getVisibility() == View.VISIBLE) type();
        if (has) return;
        pointer.stop();
        main.removeCallbacks(hold);
        okDown = false;
    }

    // ---- the page

    private WebView web(final Tab t) {
        final WebView w = new WebView(this);
        w.setBackgroundColor(0xFFFFFFFF);
        w.setFocusable(true);
        w.setFocusableInTouchMode(true);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportMultipleWindows(true);                   // so that pop-ups come to onCreateWindow
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        // The other choice lets a video start only within seconds of a click, and this stick can take longer to load one.
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setSaveFormData(false);
        // Sites give an app's web view less than they give a browser, and phone pages look lost on a TV.
        s.setUserAgentString(s.getUserAgentString().replaceFirst("\\(Linux;.*?\\)", "(Linux; Android 5.1.1)").replaceFirst("Version/\\S+ ", "").replace(" Mobile", ""));
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, false);
        w.setWebViewClient(new Pages(t));
        w.setWebChromeClient(new Extras(t));
        w.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String agent, String how, String type, long size) {
                say("Blocked a download from " + Links.host(url), 4000);
            }
        });
        return w;
    }

    private boolean ad(String url) {
        String host = Uri.parse(url).getHost();
        return blocking && host != null && !Blocker.same(host, allowed) && blocker.blocks(host);
    }

    private static WebResourceResponse nothing() {
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
    }

    private final class Pages extends WebViewClient {
        private final Tab t;

        Pages(Tab t) {
            this.t = t;
        }

        /** True to stay on this page. */
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, String url) {
            if (!url.startsWith("http://") && !url.startsWith("https://")) return true;        // links into apps and shops
            if (ad(url)) {
                say("Blocked an ad from " + Links.host(url), 2500);
                return true;
            }
            String to = Links.host(url);
            // Some pages open what was clicked in a new window and turn themselves into an ad. Play still opens the first.
            if (SystemClock.elapsedRealtime() - blockedAt < 1500 && !Blocker.same(to, t.site)) return true;
            if (blocking && Blocker.takeover(t.site, to, t.clicked, t.going, link(v))) {
                if (t == top()) blocked(url);
                return true;
            }
            t.going = true;
            return false;
        }

        /** The website that the link under the last click leads to. */
        private String link(WebView v) {
            Message m = main.obtainMessage();
            v.requestFocusNodeHref(m);                       // fills it in before it returns
            String url = m.getData().getString("url");
            return url == null ? "" : Links.host(url);
        }

        /** Runs on the engine's own threads, for everything a page loads. */
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            return ad(r.getUrl().toString()) ? nothing() : null;
        }

        @Override
        public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
            t.site = Links.host(url);
            t.clicked = t.going = false;
            t.loading = true;
            if (t == top()) bar(5);
        }

        /** A new page has just begun to arrive. */
        @Override
        public void doUpdateVisitedHistory(WebView v, String url, boolean again) {
            v.evaluateJavascript(BOXES, null);
        }

        @Override
        public void onPageFinished(WebView v, String url) {
            t.loading = false;
            if (t == top()) bar(100);
            if (url.startsWith(SEARCH)) v.evaluateJavascript(RESULTS, null);
        }

        @Override
        public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) {
            h.cancel();
            if (v.getUrl() == null || v.getUrl().equals(e.getUrl())) say(Links.host(e.getUrl()) + " isn't secure, so it wasn't opened", 5000);
        }
    }

    private final class Extras extends WebChromeClient {
        private final Tab t;

        Extras(Tab t) {
            this.t = t;
        }

        @Override
        public void onProgressChanged(WebView v, int percent) {
            if (t.loading && t == top()) bar(percent);
        }

        /**
         * A page wants a new window. Its address only shows once something loads it, so a web view that
         * nobody sees does that, and is thrown away as soon as it knows.
         */
        @Override
        public boolean onCreateWindow(WebView from, boolean dialog, boolean clicked, Message reply) {
            if (!clicked) return false;
            final WebView probe = new WebView(BrowserActivity.this);
            probe.setWebViewClient(new WebViewClient() {
                private boolean done;

                private void found(final String url) {
                    if (done || !url.startsWith("http")) return;
                    done = true;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            probe.stopLoading();
                            popup(t, url);
                        }
                    });
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView v, String url) {
                    found(url);
                    return true;
                }

                @Override
                public synchronized WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                    found(r.getUrl().toString());
                    return nothing();
                }
            });
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    probe.destroy();
                }
            }, 4000);
            ((WebView.WebViewTransport) reply.obj).setWebView(probe);
            reply.sendToTarget();
            return true;
        }

        @Override
        public void onShowCustomView(View v, CustomViewCallback done) {
            if (full != null) {
                done.onCustomViewHidden();
                return;
            }
            full = v;
            fullDone = done;
            root.addView(v, root.indexOfChild(pages) + 1, new FrameLayout.LayoutParams(-1, -1));
            v.setBackgroundColor(Color.BLACK);
            pages.setVisibility(View.INVISIBLE);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        @Override
        public void onHideCustomView() {
            if (full == null) return;
            pages.setVisibility(View.VISIBLE);
            root.removeView(full);
            full = null;
            fullDone.onCustomViewHidden();
            fullDone = null;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            top().view.requestFocus();
        }

        // Message boxes are how fake warnings hold on to people. None of them get to stop the page.

        @Override
        public boolean onJsAlert(WebView v, String url, String text, JsResult r) {
            r.confirm();
            if (waiting == null) say("This page tried to show a message. It was blocked", 3000);      // never its words: they would look like ours
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView v, String url, String text, JsResult r) {
            r.cancel();
            return true;
        }

        @Override
        public boolean onJsPrompt(WebView v, String url, String text, String preset, JsPromptResult r) {
            r.cancel();
            return true;
        }

        @Override
        public boolean onJsBeforeUnload(WebView v, String url, String text, JsResult r) {
            r.confirm();
            return true;
        }

        @Override
        public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback c) {
            c.invoke(origin, false, false);
        }

        @Override
        public void onPermissionRequest(final PermissionRequest r) {
            boolean video = false;
            for (String what : r.getResources()) video |= what.equals(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID);
            if (video) r.grant(new String[]{PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID});            // films with copy protection
            else r.deny();
        }
    }

    private void leaveFull() {
        if (fullDone != null) fullDone.onCustomViewHidden();
        if (full == null) return;
        pages.setVisibility(View.VISIBLE);
        root.removeView(full);
        full = null;
        fullDone = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!tabs.isEmpty()) top().view.requestFocus();
    }

    /** A new window that was clicked on. From the same website it is a tab; anything else has to be asked for. */
    private void popup(Tab from, String url) {
        if (isFinishing() || tabs.isEmpty() || from != top()) return;
        if (!ad(url) && Blocker.same(Links.host(url), from.site)) {
            newTab();
            go(url);
        } else {
            blocked(url);
        }
    }

    private void blocked(String url) {
        blockedAt = SystemClock.elapsedRealtime();
        boolean ad = ad(url);
        say("Blocked a pop-up from " + Links.host(url) + (ad ? "" : "   ·   Play opens it"), 5000);
        waiting = ad ? null : url;
    }

    // ---- what is drawn over the page

    private int dp(float v) {
        return Math.round(v * px);
    }

    private static GradientDrawable box(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private void build() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0D0E10);
        pages = new FrameLayout(this);
        root.addView(pages, new FrameLayout.LayoutParams(-1, -1));

        progress = new View(this);
        progress.setBackgroundColor(0xFF4DA3FF);
        progress.setPivotX(0);
        progress.setScaleX(0);
        root.addView(progress, new FrameLayout.LayoutParams(-1, dp(5), Gravity.TOP));

        toast = new TextView(this);
        toast.setTypeface(DroidPen.face(1));
        toast.setTextSize(0, dp(28));
        toast.setTextColor(0xFFF2F3F4);
        toast.setSingleLine(true);
        toast.setEllipsize(TextUtils.TruncateAt.END);
        toast.setMaxWidth(dp(1700));
        toast.setPadding(dp(36), dp(18), dp(36), dp(20));
        toast.setBackground(box(0xF21B1D20, dp(40)));
        toast.setAlpha(0);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        at.bottomMargin = dp(48);
        root.addView(toast, at);

        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(96), dp(40), dp(96), dp(28));
        bar.setBackgroundColor(0xF20D0E10);
        address = new EditText(this);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        address.setHint("Search or type an address");
        address.setHintTextColor(0xFFA3A8AD);
        address.setSingleLine(true);
        address.setLongClickable(false);                     // that opens the keyboard with the old address still in it
        dress(address);
        address.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                type();
            }
        });
        address.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (action == EditorInfo.IME_ACTION_PREVIOUS) {      // what the TV's keyboard makes of Back
                    keyboard().hideSoftInputFromWindow(address.getWindowToken(), 0);
                    return true;
                }
                String s = v.getText().toString().trim();
                if (e != null && e.getAction() != KeyEvent.ACTION_DOWN || s.isEmpty()) return true;
                go(Links.wanted(s, SEARCH));
                return true;
            }
        });
        bar.addView(address, new LinearLayout.LayoutParams(0, dp(76), 1));
        button("Reload", new Runnable() {
            @Override
            public void run() {
                top().view.reload();
                hideBar();
            }
        });
        button("Bookmark", new Runnable() {
            @Override
            public void run() {
                String url = top().view.getUrl();
                hideBar();
                if (url == null || !url.startsWith("http")) return;
                startService(new Intent(BrowserActivity.this, HomeService.class).putExtra("save", url));
                say("Saved in Bookmarks", 3000);
            }
        });
        adsButton = button("", new Runnable() {
            @Override
            public void run() {
                blocking = !blocking;
                prefs.edit().putBoolean("blocking", blocking).apply();
                hideBar();
                top().view.reload();
                say(blocking ? "Ads are blocked" : "Ads are allowed until you change it back", 3500);
            }
        });
        button("Forget sites", new Runnable() {
            @Override
            public void run() {
                CookieManager.getInstance().removeAllCookies(null);
                WebStorage.getInstance().deleteAllData();
                top().view.clearCache(true);
                hideBar();
                say("Cookies and saved website data are gone", 3500);
            }
        });
        bar.setVisibility(View.GONE);
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        arrow = new Arrow(this, px);
        root.addView(arrow, new FrameLayout.LayoutParams(dp(60), dp(68)));
        arrow.setPivotX(0);
        arrow.setPivotY(0);
        arrow.setTranslationX(pointer.x * px);
        arrow.setTranslationY(pointer.y * px);
        setContentView(root);
        wake();
    }

    /** The look of everything in the bar: quiet, and white when it is chosen. */
    private void dress(TextView v) {
        v.setTypeface(DroidPen.face(1));
        v.setTextSize(0, dp(28));
        v.setPadding(dp(30), 0, dp(30), dp(2));
        v.setGravity(Gravity.CENTER_VERTICAL);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, box(0xFFF2F3F4, dp(38)));
        d.addState(new int[0], box(0xFF24272B, dp(38)));
        v.setBackground(d);
        v.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{0xFF0D0E10, 0xFFD5D8DA}));
    }

    private TextView button(String name, final Runnable does) {
        TextView b = new TextView(this);
        b.setText(name);
        b.setSingleLine(true);
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        dress(b);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                does.run();
            }
        });
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-2, dp(76));
        at.leftMargin = dp(16);
        bar.addView(b, at);
        return b;
    }

    private void showBar() {
        if (full != null) return;
        pointer.stop();
        String url = top().view.getUrl();
        address.setHint("Search or type an address");
        address.setText(url == null ? "" : Links.shown(url));
        adsButton.setText(blocking ? "Ads: blocked" : "Ads: allowed");
        arrow.setVisibility(View.INVISIBLE);
        bar.setVisibility(View.VISIBLE);
        address.requestFocus();
    }

    private void hideBar() {
        if (bar.getVisibility() != View.VISIBLE) return;
        keyboard().hideSoftInputFromWindow(address.getWindowToken(), 0);
        bar.setVisibility(View.GONE);
        arrow.setVisibility(View.VISIBLE);
        wake();
        top().view.requestFocus();
    }

    /** Opens the TV's keyboard for the address. It only comes to a window that has the focus, so this waits for that. */
    private void type() {
        address.postDelayed(new Runnable() {
            @Override
            public void run() {
                typing = !hasWindowFocus();
                if (typing) return;
                address.requestFocus();
                if (address.length() > 0) address.setHint(address.getText());       // the TV's keyboard can't replace what is selected
                address.setText("");
                keyboard().showSoftInput(address, 0);
            }
        }, 150);
    }

    private InputMethodManager keyboard() {
        return (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    private void say(String s, long ms) {
        waiting = null;
        toast.setText(s);
        toast.animate().alpha(1).setDuration(150);
        main.removeCallbacks(hideToast);
        main.postDelayed(hideToast, ms);
    }

    private void bar(int percent) {
        progress.animate().cancel();
        progress.setAlpha(1);
        progress.setScaleX(percent / 100f);
        if (percent >= 100) progress.animate().alpha(0).setDuration(300);
    }

    /** The pointer: white with a dark edge, so it shows on any page. */
    private static final class Arrow extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path();

        Arrow(Context c, float px) {
            super(c);
            float k = 1.35f * px;
            shape.moveTo(3 * k, 3 * k);
            shape.lineTo(3 * k, 35 * k);
            shape.lineTo(10 * k, 27 * k);
            shape.lineTo(16 * k, 40 * k);
            shape.lineTo(22 * k, 37 * k);
            shape.lineTo(16.5f * k, 25 * k);
            shape.lineTo(27 * k, 25 * k);
            shape.close();
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(5.5f * k);
            setLayerType(LAYER_TYPE_HARDWARE, null);
        }

        @Override
        protected void onDraw(Canvas c) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xFF101214);
            c.drawPath(shape, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            c.drawPath(shape, paint);
        }
    }
}
