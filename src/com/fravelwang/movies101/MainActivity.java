package com.fravelwang.movies101;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 101Movies 的电视壳：全屏 WebView 加载线上站点，遥控器方向键/确认键交给页面自己处理，
 * 返回键先退网页历史、退不动再退出应用。
 *
 * <p>为什么加载线上地址而不是打包 dist：站点依赖 Cloudflare Pages Functions 的 /api/*
 * （TMDB 代理、片源解析、HLS 代理、设备同步），静态打包会把这些接口一起打断。
 */
public class MainActivity extends Activity {
    private static final String START_URL = "https://101movies.pages.dev/";

    private WebView web;
    private FrameLayout root;
    private TextView error;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private TextView osd;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    /** JS 观测到的状态：当前是不是「大画面正在播放，且没有弹层/按钮抢焦点」。 */
    private volatile boolean playerKeys;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setBackgroundColor(Color.BLACK);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        CookieManager.getInstance().setAcceptCookie(true);

        web.addJavascriptInterface(new ShellBridge(), "TVShell");
        web.setWebViewClient(
                new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(
                            WebView view, WebResourceRequest request) {
                        return false;
                    }

                    @Override
                    public void onPageFinished(WebView view, String url) {
                        hideError();
                        view.requestFocus();
                        view.evaluateJavascript(HOOK_JS, null);
                    }

                    @Override
                    public void onReceivedError(
                            WebView view, WebResourceRequest request, WebResourceError e) {
                        if (request != null && request.isForMainFrame()) showError();
                    }
                });

        web.setWebChromeClient(
                new WebChromeClient() {
                    @Override
                    public void onShowCustomView(View view, CustomViewCallback callback) {
                        if (customView != null) {
                            callback.onCustomViewHidden();
                            return;
                        }
                        customView = view;
                        customCallback = callback;
                        android.util.Log.i("101Movies", "custom view shown");
                        root.addView(view, new FrameLayout.LayoutParams(-1, -1));
                        if (osd != null) osd.bringToFront();
                        web.setVisibility(View.GONE);
                    }

                    @Override
                    public void onHideCustomView() {
                        hideCustom();
                    }

                    @Override
                    public void onPermissionRequest(PermissionRequest request) {
                        request.deny();
                    }
                });

        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        error = new TextView(this);
        error.setText("网络连接失败\n按遥控器「确定」重试");
        error.setTextColor(Color.WHITE);
        error.setTextSize(28);
        error.setGravity(android.view.Gravity.CENTER);
        error.setBackgroundColor(Color.BLACK);
        error.setVisibility(View.GONE);
        root.addView(error, new FrameLayout.LayoutParams(-1, -1));

        osd = new TextView(this);
        osd.setTextColor(Color.WHITE);
        osd.setTextSize(30);
        osd.setGravity(android.view.Gravity.CENTER);
        osd.setBackgroundColor(0x99000000);
        int padX = (int) (36 * getResources().getDisplayMetrics().density);
        int padY = (int) (16 * getResources().getDisplayMetrics().density);
        osd.setPadding(padX, padY, padX, padY);
        osd.setVisibility(View.GONE);
        FrameLayout.LayoutParams osdLp =
                new FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
        osdLp.topMargin = (int) (36 * getResources().getDisplayMetrics().density);
        root.addView(osd, osdLp);

        setContentView(root);
        if (state != null) web.restoreState(state);
        else web.loadUrl(START_URL);
        hideSystemUi();
    }

    /**
     * 播放页的方向键由壳直接转成 video 操作并给 OSD 反馈。
     *
     * <p>站点自己的播放器快捷键有两道门槛：焦点在按钮/底部栏上时忽略左右键；OK/Enter 没绑播放。
     * 电视上从选集按钮点进播放页，焦点正好停在按钮上，所以看起来“遥控器没反应”。这里在播放路由里
     * 先吃掉这几个键，直接操作 &lt;video&gt;，再用屏幕上的提示条回显动作。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && web != null && playerKeys) {
            android.util.Log.i("101Movies", "player key=" + event.getKeyCode());
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    togglePlay();
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    seekBy(10);
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    seekBy(-10);
                    return true;
                default:
                    break;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    /** 页面把「现在该不该由壳接管播放键」推给原生，避免在弹层/按钮上抢键。 */
    private final class ShellBridge {
        @android.webkit.JavascriptInterface
        public void setPlayerKeys(String on) {
            playerKeys = "1".equals(on);
        }
    }

    private static final String HOOK_JS =
            "(function(){if(window.__tvShellHooked)return;window.__tvShellHooked=true;"
                    + "function bigVideo(){var vs=document.querySelectorAll('video'),best=null,bestA=0;"
                    + "for(var i=0;i<vs.length;i++){var v=vs[i],r=v.getBoundingClientRect();"
                    + "if(r.width<400||r.height<200)continue;"
                    + "if(getComputedStyle(v).display==='none'||getComputedStyle(v).visibility==='hidden')continue;"
                    + "var a=r.width*r.height;if(a>bestA){bestA=a;best=v;}}"
                    + "return best;}"
                    + "function overlayOpen(){var els=document.querySelectorAll('.episodes-popover,.modal-backdrop');"
                    + "for(var i=0;i<els.length;i++){var e=els[i];if(e.offsetParent!==null)return true;}return false;}"
                    + "function interactive(el){if(!el)return false;var t=(el.tagName||'').toLowerCase();"
                    + "if(t==='input'||t==='textarea'||t==='select'||el.isContentEditable)return true;"
                    + "return !!(el.closest&&el.closest('button,a,.player-bottom-bar,.episodes-popover,.back-btn,.modal-backdrop'));}"
                    + "function update(){try{var ok=!!bigVideo()&&!overlayOpen()&&!interactive(document.activeElement);"
                    + "if(window.TVShell)TVShell.setPlayerKeys(ok?'1':'0');}catch(e){}}"
                    + "function popKeys(e){var pop=document.querySelector('.episodes-popover');"
                    + "if(!pop||pop.offsetParent===null)return;"
                    + "var btns=Array.prototype.slice.call(pop.querySelectorAll('.episode-btn'));"
                    + "if(!btns.length)return;var i=btns.indexOf(document.activeElement);"
                    + "if(e.key==='ArrowRight'||e.key==='ArrowLeft'||e.key==='ArrowUp'||e.key==='ArrowDown'){"
                    + "e.preventDefault();e.stopPropagation();"
                    + "if(i<0){btns[0].focus();btns[0].scrollIntoView({block:'nearest'});return;}"
                    + "var cols=1,top=btns[0].offsetTop;"
                    + "for(var k=1;k<btns.length;k++){if(btns[k].offsetTop===top)cols++;else break;}"
                    + "var n=i;"
                    + "if(e.key==='ArrowRight')n=Math.min(btns.length-1,i+1);"
                    + "else if(e.key==='ArrowLeft')n=Math.max(0,i-1);"
                    + "else if(e.key==='ArrowDown')n=Math.min(btns.length-1,i+cols);"
                    + "else n=Math.max(0,i-cols);"
                    + "btns[n].focus();btns[n].scrollIntoView({block:'nearest'});return;}"
                    + "if(e.key==='Enter'||e.key===' '){if(i>=0){e.preventDefault();e.stopPropagation();btns[i].click();}}}"
                    + "document.addEventListener('keydown',popKeys,true);"
                    + "setInterval(update,400);"
                    + "['focusin','focusout','click'].forEach(function(n){document.addEventListener(n,update,true);});"
                    + "update();})()";

    private boolean isPlayerPage() {
        String url = web == null ? null : web.getUrl();
        return url != null && url.contains("/player/");
    }

    /** 当前可见面积最大的 video；站点播放页只有一个主画面。 */
    private static final String VIDEO_PICK =
            "var vs=document.querySelectorAll('video'),v=null;"
                    + "for(var i=0;i<vs.length;i++){var r=vs[i].getBoundingClientRect();"
                    + "if(r.width>200&&r.height>100){v=vs[i];break;}}"
                    + "if(!v&&vs.length)v=vs[0];";

    private void togglePlay() {
        if (web == null) return;
        web.evaluateJavascript(
                "(function(){" + VIDEO_PICK
                        + "if(!v)return 'novideo';if(v.paused){v.play();return 'play';}else{v.pause();return 'pause';}})()",
                value -> android.util.Log.i("101Movies", "toggle -> " + value));
        showOsd("播放 / 暂停");
    }

    private void seekBy(int seconds) {
        if (web == null) return;
        web.evaluateJavascript(
                "(function(){" + VIDEO_PICK
                        + "if(!v)return 'novideo';var d=isFinite(v.duration)?v.duration:(v.currentTime+"
                        + seconds
                        + ");v.currentTime=Math.max(0,Math.min(d,v.currentTime+"
                        + seconds
                        + "));return 't='+v.currentTime.toFixed(1)+' d='+(isFinite(v.duration)?v.duration.toFixed(1):'-');})()",
                value -> android.util.Log.i("101Movies", "seek -> " + value));
        showOsd(seconds > 0 ? ("快进 " + seconds + " 秒") : ("快退 " + (-seconds) + " 秒"));
    }

    private void showOsd(String text) {
        if (osd == null) return;
        osd.setText(text);
        osd.setVisibility(View.VISIBLE);
        ui.removeCallbacksAndMessages(null);
        ui.postDelayed(
                () -> {
                    if (osd != null) osd.setVisibility(View.GONE);
                },
                1600);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (customView != null) {
                hideCustom();
                return true;
            }
            if (web.canGoBack()) {
                web.goBack();
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
                && error.getVisibility() == View.VISIBLE) {
            hideError();
            web.reload();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void hideCustom() {
        if (customView == null) return;
        android.util.Log.i("101Movies", "custom view hidden");
        root.removeView(customView);
        customView = null;
        web.setVisibility(View.VISIBLE);
        if (osd != null) osd.bringToFront();
        if (customCallback != null) {
            customCallback.onCustomViewHidden();
            customCallback = null;
        }
    }

    private void showError() {
        if (error != null) error.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        if (error != null) error.setVisibility(View.GONE);
    }

    private void hideSystemUi() {
        getWindow()
                .getDecorView()
                .setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    protected void onPause() {
        if (web != null) {
            web.onPause();
            web.pauseTimers();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            web.onResume();
            web.resumeTimers();
            web.requestFocus();
        }
        hideSystemUi();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
