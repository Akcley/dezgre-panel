package com.dezgre.mobile;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

public final class PanelWebActivity extends Activity {
    public static final String EXTRA_ACCESS_URL = "dezgre_panel_access_url";
    private static final int FILE_CHOOSER_REQUEST = 6201;
    private static final int PANEL_LIGHT_BG = DezgrePreloadView.LIGHT_BG;
    private static final int PANEL_DARK_BG = DezgrePreloadView.DARK_BG;
    /** Lo máximo que la pantalla de carga espera a que /panel/access abra el panel. */
    private static final long ACCESS_HOLD_MS = 12000L;

    private static volatile java.lang.ref.WeakReference<PanelWebActivity> payForeground=new java.lang.ref.WeakReference<>(null);
    static void refreshPaymentRequests(){
        PanelWebActivity panel=payForeground.get();
        if(panel!=null)panel.runOnUiThread(()->{if(!panel.isFinishing()&&!panel.isDestroyed()&&payForeground.get()==panel)PaySetupActivity.offer(panel,true);});
    }
    private final android.os.Handler payHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable payPoll=new Runnable(){public void run(){PaySetupActivity.offer(PanelWebActivity.this);payHandler.postDelayed(this,120000L);}};
    private final android.os.Handler smsHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable smsHeartbeat = new Runnable() {
        @Override public void run() {
            SmsGatewayRuntime.heartbeat(getApplicationContext(), new SecurePushStore(PanelWebActivity.this).loadPushToken());
            smsHandler.postDelayed(this, 5000L);
        }
    };
    private FrameLayout root;
    private WebView webView;
    private DezgrePreloadView preload;

    /** Notificación tocada que el panel todavía no abrió. */
    private static volatile String noticeType, noticeId;
    private static volatile java.lang.ref.WeakReference<PanelWebActivity> alive = new java.lang.ref.WeakReference<>(null);

    static void rememberNotice(String type, String id) {
        if (type == null || !type.matches("[A-Z_]{3,60}")) return;
        noticeType = type;
        noticeId = id != null && id.matches("[0-9]{1,18}") ? id : "";
    }

    /** true si el panel ya está abierto debajo: basta con volver a él. */
    static boolean noticeCanWait() {
        PanelWebActivity panel = alive.get();
        return noticeType != null && panel != null && !panel.isFinishing() && !panel.isDestroyed();
    }

    private void openNotice() {
        if (noticeType == null || webView == null || !preloadDismissed) return;
        String url = webView.getUrl();
        if (url == null || isPanelLogin(url) || isPanelAccess(url)) return;
        String script = "window.__dezgreAviso={type:'" + noticeType + "',id:'" + noticeId
                + "'};window.dispatchEvent(new Event('dezgre:aviso'));";
        noticeType = null;
        webView.evaluateJavascript(script, null);
    }
    private ValueCallback<Uri[]> fileChooserCallback;
    private boolean mainFrameCommitted = false;
    private boolean preloadDismissed = false;
    private int currentPanelColor = PANEL_LIGHT_BG;
    /** Fondo que la propia web dice que está pintando en cada tema (0 = todavía no lo dijo). */
    private int webLightColor, webDarkColor;
    private long accessHoldStarted;
    /** Última página del panel: ahí se vuelve si el sistema cierra la app o la página. */
    private String lastPageUrl;
    private static long lastRebuildAt = -60000L;
    private static final String STATE_URL = "dezgre.url";
    private long lastReopenAt;
    private int themeResolveAttempts = 0;
    private boolean sessionBusy = false;
    private boolean clearHistoryOnFinish = false;
    private ApiClient sessionApiClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean startDark = DezgrePreloadView.dark(this);
        int startColor = startDark ? PANEL_DARK_BG : PANEL_LIGHT_BG;
        currentPanelColor = startColor;
        Window window = getWindow();
        Edges.bars(window, startColor, startColor);
        // Lo que asoma mientras sube el teclado es la ventana: debe tener el color del tema, no blanco.
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(startColor));
        setLightSystemBars(!startDark);

        String accessUrl = getIntent().getStringExtra(EXTRA_ACCESS_URL);
        if (accessUrl == null || !isHttpsUrl(accessUrl)) {
            Toast.makeText(this, "No se pudo abrir DEZGRE de forma segura.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(startColor);

        webView = new WebView(this);
        webView.setBackgroundColor(startColor);
        webView.setAlpha(0f);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        webView.setNestedScrollingEnabled(true);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        if (Build.VERSION.SDK_INT >= 26) {
            // false: la página conserva su prioridad con la app oculta o la pantalla apagada,
            // para que al volver siga donde estaba sin cargar de nuevo.
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        }
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        preload = new DezgrePreloadView(this);
        root.addView(preload, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        setContentView(root);
        configureWebView();
        startAccessHold();

        if (savedInstanceState != null) {
            lastPageUrl = savedInstanceState.getString(STATE_URL);
            // La pantalla de carga se queda hasta que la página se pinta: nunca una pantalla vacía.
            if (webView.restoreState(savedInstanceState) != null) return;
            if (lastPageUrl != null) {
                webView.loadUrl(lastPageUrl);
                return;
            }
        }
        webView.loadUrl(accessUrl);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (webView != null) webView.saveState(outState);
        if (lastPageUrl != null) outState.putString(STATE_URL, lastPageUrl);
        super.onSaveInstanceState(outState);
    }

    private void configureWebView() {
        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) cookieManager.setAcceptThirdPartyCookies(webView, true);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setBlockNetworkImage(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setTextZoom(100);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= 21) settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        // DEZGRE's own data-panel-theme is authoritative. Disable manufacturer/WebView
        // algorithmic recoloring so the same DOM paints consistently across devices.
        if (Build.VERSION.SDK_INT >= 33) {
            settings.setAlgorithmicDarkeningAllowed(false);
        } else if (Build.VERSION.SDK_INT >= 29) {
            settings.setForceDark(WebSettings.FORCE_DARK_OFF);
        }

        String userAgent = settings.getUserAgentString();
        if (userAgent == null) userAgent = "Android WebView";
        final String dezgreMobileMarker = "DEZGRE-Mobile/Android";
        if (!userAgent.contains(dezgreMobileMarker)) {
            userAgent = userAgent + " " + dezgreMobileMarker;
        }
        // Lets the panel offer the WhatsApp Business helper only where it exists.
        if (!userAgent.contains("DEZGRE-WSP")) userAgent = userAgent + " DEZGRE-WSP/1";
        // DEZGRE-APP/2: the panel serves the app design (bottom bar, "Más", mobile forms).
        if (!userAgent.contains("DEZGRE-APP/")) userAgent = userAgent + " DEZGRE-APP/2";
        // This build can switch store and log out natively (dezgre://store, dezgre://session).
        if (!userAgent.contains("DEZGRE-NATIVE/")) userAgent = userAgent + " DEZGRE-NATIVE/4";
        settings.setUserAgentString(userAgent);

        // Theme-only bridge: no tokens, URLs, routing or privileged operations are exposed.
        webView.addJavascriptInterface(new ThemeBridge(), "DEZGRENativeTheme");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleNavigation(request == null ? null : request.getUrl());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(url == null ? null : Uri.parse(url));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                mainFrameCommitted = false;
                themeResolveAttempts = 0;
                // Keep the last resolved native color while the new document starts, then
                // seed the document as soon as JavaScript becomes available.
                applyNativeThemeColor(currentPanelColor);
                view.postDelayed(() -> synchronizePanelTheme(view, false), 40L);
                if (isPanelLogin(url)) sessionExpired();
            }

            /** Los cambios de página dentro de la web no recargan: llegan solo por aquí. */
            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (url != null && url.startsWith("https://") && !isPanelLogin(url) && !isPanelAccess(url)) lastPageUrl = url;
                if (isPanelLogin(url)) sessionExpired();
                else if (!preloadDismissed && !isPanelAccess(url)) {
                    themeResolveAttempts = 0;
                    view.postDelayed(() -> synchronizePanelTheme(view, true), 60L);
                }
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                mainFrameCommitted = true;
                // Resolve the real panel theme before exposing the WebView, avoiding a
                // device-dependent light frame when React has not mounted .panelShell yet.
                synchronizePanelTheme(view, true);
                scheduleThemeConfirmations(view);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (!isPanelLogin(url) && !isPanelAccess(url)) {
                    DezgreWidgets.remember(PanelWebActivity.this, url);
                    DezgreWidgets.refresh(PanelWebActivity.this);
                }
                mainFrameCommitted = true;
                // Al cambiar de tienda, "atrás" no debe volver a la tienda anterior.
                if (clearHistoryOnFinish && url != null && !url.contains("/panel/access")) {
                    clearHistoryOnFinish = false;
                    view.clearHistory();
                }
                CookieManager.getInstance().flush();
                synchronizePanelTheme(view, true);
                scheduleThemeConfirmations(view);
            }

            /** El sistema cerró la página para liberar memoria: se vuelve a abrir donde estaba, sin cerrar la app. */
            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                if (view == webView) rebuildPanel();
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    Toast.makeText(PanelWebActivity.this,
                            "No se pudo cargar DEZGRE. Revisa tu conexión e inténtalo nuevamente.",
                            Toast.LENGTH_LONG).show();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                    WebView webView,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams
            ) {
                if (fileChooserCallback != null) fileChooserCallback.onReceiveValue(null);
                fileChooserCallback = filePathCallback;
                Intent chooserIntent;
                try {
                    chooserIntent = fileChooserParams.createIntent();
                } catch (Exception ignored) {
                    chooserIntent = new Intent(Intent.ACTION_GET_CONTENT);
                    chooserIntent.addCategory(Intent.CATEGORY_OPENABLE);
                    chooserIntent.setType("*/*");
                }
                try {
                    startActivityForResult(Intent.createChooser(chooserIntent, "Seleccionar archivo"), FILE_CHOOSER_REQUEST);
                    return true;
                } catch (ActivityNotFoundException error) {
                    fileChooserCallback = null;
                    Toast.makeText(PanelWebActivity.this, "No hay un selector de archivos disponible.", Toast.LENGTH_LONG).show();
                    return false;
                }
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long contentLength) {
                download(url, userAgent, contentDisposition, mimeType);
            }
        });
    }

    private void rebuildPanel() {
        WebView gone = webView;
        webView = null;
        if (root != null) root.removeView(gone);
        gone.destroy();
        long now = android.os.SystemClock.elapsedRealtime();
        // Si se cae dos veces seguidas no se insiste.
        if (now - lastRebuildAt < 20000L) {
            finish();
            return;
        }
        lastRebuildAt = now;
        recreate();
    }

    private static boolean isPanelPage(String url, String page) {
        if (url == null) return false;
        String path = Uri.parse(url).getPath();
        return path != null && (path.equals(page) || path.startsWith(page + "/"));
    }

    static boolean isPanelLogin(String url) { return isPanelPage(url, "/panel/login"); }

    static boolean isPanelAccess(String url) { return isPanelPage(url, "/panel/access"); }

    /** "Abriendo tu tienda…" se queda detrás de la pantalla de carga hasta que abre el panel. */
    private boolean holdingForAccess() {
        return webView != null && isPanelAccess(webView.getUrl())
                && android.os.SystemClock.elapsedRealtime() - accessHoldStarted < ACCESS_HOLD_MS;
    }

    private void startAccessHold() {
        accessHoldStarted = android.os.SystemClock.elapsedRealtime();
        final long started = accessHoldStarted;
        // Si la web se queda pegada, se muestra igual lo que haya en vez de cargar para siempre.
        if (root != null) root.postDelayed(() -> {
            if (started == accessHoldStarted) dismissPreload(true);
        }, ACCESS_HOLD_MS + 200L);
    }

    /** La web pidió iniciar sesión: la app no muestra esa página, renueva el acceso o abre su inicio. */
    private void sessionExpired() {
        if (sessionBusy || !panelIsOwn()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        showPreload();
        if (lastReopenAt > 0 && now - lastReopenAt < 60000L) {
            logoutSession();
            return;
        }
        lastReopenAt = now;
        sessionBusy = true;
        PanelSession.reopen(this, sessionApi(), new PanelSession.Done() {
            @Override public void ok(String accessUrl) {
                sessionBusy = false;
                if (webView == null) return;
                clearHistoryOnFinish = true;
                startAccessHold();
                webView.loadUrl(accessUrl);
            }
            @Override public void fail(String message) {
                sessionBusy = false;
                dismissPreload(true);
                Toast.makeText(PanelWebActivity.this, message, Toast.LENGTH_LONG).show();
            }
        }, this::goToNativeStart);
    }

    /** Pantalla de inicio de la app, sin restos de la sesión web. */
    private void goToNativeStart() {
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        startActivity(new Intent(this, AppActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    /** Vuelve a cubrir el panel mientras se abre otra tienda. */
    private void showPreload() {
        if (root == null) return;
        if (preload == null) {
            preload = new DezgrePreloadView(this);
            root.addView(preload, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        preload.animate().cancel();
        preload.setAlpha(1f);
        preloadDismissed = false;
    }

    private void dismissPreload(boolean animate) {
        if (preloadDismissed || holdingForAccess() || (webView != null && isPanelLogin(webView.getUrl()) && sessionBusy)) return;
        preloadDismissed = true;
        if (webView != null) webView.post(this::openNotice);
        if (webView != null) {
            if (animate) {
                webView.animate().alpha(1f).setDuration(180L).start();
            } else {
                webView.setAlpha(1f);
            }
        }
        if (preload == null) return;
        if (!animate) {
            root.removeView(preload);
            preload = null;
            return;
        }
        final DezgrePreloadView current = preload;
        current.animate().alpha(0f).setStartDelay(DezgrePreloadView.remaining()).setDuration(180L).withEndAction(() -> {
            if (root != null) root.removeView(current);
            if (preload == current) preload = null;
        }).start();
    }

    private void scheduleThemeConfirmations(final WebView view) {
        if (view == null) return;
        view.postDelayed(() -> synchronizePanelTheme(view, false), 120L);
        view.postDelayed(() -> synchronizePanelTheme(view, false), 420L);
    }

    private void synchronizePanelTheme(final WebView view, final boolean dismissWhenResolved) {
        if (view == null || Build.VERSION.SDK_INT < 19) {
            if (dismissWhenResolved) dismissPreload(true);
            return;
        }

        String javascript = "(function(){"
                + "var id='dezgre-native-app-shell-v0125';"
                + "var root=document.documentElement,body=document.body;"
                + "if(!root)return 'pending';"
                + "if(!document.getElementById(id)){"
                + "var s=document.createElement('style');s.id=id;"
                + "s.textContent='html{scroll-behavior:auto!important}html,body,body>div:first-child,#__next,.panelShell,.panelContent,.panelRouteTransition{background-color:var(--dezgre-app-bg,#f4f4f5)!important}.panelMobileTopbar{-webkit-backdrop-filter:none!important;backdrop-filter:none!important}.panelRouteTransition{animation:none!important}.panelSidebar{will-change:transform}.panelDrawerBackdrop{will-change:opacity}.panelDashboard .internalToolsGrid>a::before{display:none!important}@media(max-width:1023px){html,body{margin:0!important;width:100%!important;height:100%!important;min-height:0!important;overflow:hidden!important;overscroll-behavior:none!important;touch-action:auto!important}body>div:first-child,#__next{height:100%!important;min-height:0!important;overflow:hidden!important}.panelShell{display:flex!important;flex-direction:column!important;width:100%!important;height:100dvh!important;min-height:0!important;overflow:hidden!important;touch-action:auto!important}.panelMobileTopbar{position:relative!important;top:auto!important;flex:0 0 auto!important}.panelContent{position:relative!important;flex:1 1 auto!important;width:100%!important;height:auto!important;min-height:0!important;max-height:none!important;overflow-y:auto!important;overflow-x:hidden!important;overscroll-behavior:none!important;scroll-behavior:auto!important;touch-action:pan-y!important;-webkit-overflow-scrolling:touch!important;will-change:scroll-position!important;scrollbar-width:none!important}.panelContent::-webkit-scrollbar{display:none!important;width:0!important;height:0!important}.panelContent>*{touch-action:auto}.panelDrawerBackdrop{touch-action:none}.panelSidebar{touch-action:pan-y!important}}';"
                + "(document.head||root).appendChild(s);"
                + "}"
                + "function bg(el,c){if(el&&el.style)el.style.setProperty('background-color',c,'important');}"
                + "function notify(mode){try{if(window.DEZGRENativeTheme&&window.DEZGRENativeTheme.onThemeChanged)window.DEZGRENativeTheme.onThemeChanged(mode);}catch(e){}}"
                + "function applyTheme(){"
                + "var shell=document.querySelector('.panelShell');"
                + "if(!shell)return 'pending';"
                + "var mode=shell.getAttribute('data-panel-theme');"
                + "if(mode!=='dark'&&mode!=='light')return 'pending';"
                + "var ax=document.querySelector('.ax');"
                + "var c=(ax&&getComputedStyle(ax).getPropertyValue('--bg').trim())||(mode==='dark'?'#0b0b0c':'#f4f4f5');"
                + "root.style.setProperty('--dezgre-app-bg',c);"
                + "bg(root,c);bg(body,c);"
                + "if(body)bg(body.firstElementChild,c);"
                + "bg(document.getElementById('__next'),c);"
                + "var nodes=document.querySelectorAll('.panelShell,.panelContent,.panelRouteTransition');"
                + "for(var i=0;i<nodes.length;i++)bg(nodes[i],c);"
                + "try{if(ax&&window.DEZGRENativeTheme&&window.DEZGRENativeTheme.onColor)window.DEZGRENativeTheme.onColor(mode,c);}catch(e){}"
                + "notify(mode);"
                + "return mode;"
                + "}"
                + "function attachThemeObserver(){"
                + "var shell=document.querySelector('.panelShell');"
                + "if(!shell)return false;"
                + "if(window.__dezgreObservedShell!==shell){"
                + "if(window.__dezgreThemeObserver)window.__dezgreThemeObserver.disconnect();"
                + "var mo=new MutationObserver(function(){applyTheme();});"
                + "mo.observe(shell,{attributes:true,attributeFilter:['data-panel-theme']});"
                + "window.__dezgreThemeObserver=mo;"
                + "window.__dezgreObservedShell=shell;"
                + "}"
                + "return true;"
                + "}"
                + "var mode=applyTheme();"
                + "if(attachThemeObserver()){"
                + "mode=applyTheme();"
                + "if(window.__dezgreThemeBootObserver){window.__dezgreThemeBootObserver.disconnect();window.__dezgreThemeBootObserver=null;}"
                + "}else if(!window.__dezgreThemeBootObserver){"
                + "var boot=new MutationObserver(function(){"
                + "if(attachThemeObserver()){applyTheme();boot.disconnect();window.__dezgreThemeBootObserver=null;}"
                + "});"
                + "boot.observe(root,{childList:true,subtree:true});"
                + "window.__dezgreThemeBootObserver=boot;"
                + "}"
                + "return mode;"
                + "})();";

        view.evaluateJavascript(javascript, value -> {
            String mode = value == null ? "" : value.replace("\"", "").trim();
            if ("dark".equals(mode) || "light".equals(mode)) {
                applyPanelMode(mode);
                if (dismissWhenResolved) dismissPreload(true);
            } else if (dismissWhenResolved) {
                // The boot observer resolves slower WebViews. A bounded probe is only a
                // compatibility fallback so a malformed page can never trap the preload.
                if (themeResolveAttempts < 10) {
                    themeResolveAttempts++;
                    view.postDelayed(() -> synchronizePanelTheme(view, true), 80L);
                } else {
                    dismissPreload(true);
                }
            }
        });
    }

    /** El celular cambió de tema: la página lo vuelve a preguntar si está en "Sistema". */
    private void announceSystemTheme() {
        if (webView != null) webView.evaluateJavascript("window.dispatchEvent(new Event('dezgre:system-theme'));", null);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        announceSystemTheme();
    }

    private final class ThemeBridge {
        /** Forma de la pantalla de Inicio (solo cajas y colores) para el esqueleto de carga. */
        @JavascriptInterface
        public void onLayout(String layout) {
            DezgrePreloadView.rememberLayout(PanelWebActivity.this, layout);
        }

        @JavascriptInterface
        public boolean systemDark() {
            return DezgrePreloadView.systemDark(PanelWebActivity.this);
        }

        @JavascriptInterface
        public String preference() {
            return DezgrePreloadView.choice(PanelWebActivity.this);
        }

        @JavascriptInterface
        public void onPreference(String choice) {
            DezgrePreloadView.rememberChoice(PanelWebActivity.this, choice);
        }

        /** La versión instalada, sin el sufijo de la compilación. */
        @JavascriptInterface
        public String appVersion() {
            try {
                return getPackageManager().getPackageInfo(getPackageName(), 0).versionName.replace("-preview", "");
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                return "";
            }
        }

        @JavascriptInterface
        public String appIcons() {
            return AppIcons.OPTIONS;
        }

        @JavascriptInterface
        public String appIcon() {
            return AppIcons.chosen(PanelWebActivity.this);
        }

        @JavascriptInterface
        public void onAppIcon(String choice) {
            AppIcons.choose(PanelWebActivity.this, choice);
        }

        @JavascriptInterface
        public void onThemeChanged(String mode) {
            if (!"dark".equalsIgnoreCase(mode) && !"light".equalsIgnoreCase(mode)) return;
            runOnUiThread(() -> {
                applyPanelMode(mode);
                if (mainFrameCommitted) dismissPreload(true);
            });
        }

        /** El fondo exacto de la pantalla abierta, para que las barras del celular no hagan corte. */
        @JavascriptInterface
        public void onColor(String mode, String hex) {
            if (hex == null || !hex.trim().matches("#[0-9a-fA-F]{6}")) return;
            final int color = Color.parseColor(hex.trim());
            final boolean dark = "dark".equalsIgnoreCase(mode);
            // Un fondo claro en tema oscuro (o al revés) es una lectura a medio pintar: se ignora.
            if (isLightColor(color) == dark) return;
            runOnUiThread(() -> {
                if (dark) webDarkColor = color;
                else webLightColor = color;
                applyPanelMode(mode);
            });
        }
    }

    private void applyPanelMode(String mode) {
        boolean dark = "dark".equalsIgnoreCase(mode);
        DezgrePreloadView.rememberDark(this, dark);
        int fromWeb = dark ? webDarkColor : webLightColor;
        applyNativeThemeColor(fromWeb != 0 ? fromWeb : dark ? PANEL_DARK_BG : PANEL_LIGHT_BG);
    }

    private void applyNativeThemeColor(int color) {
        currentPanelColor = color;
        if (root != null) root.setBackgroundColor(color);
        if (webView != null) webView.setBackgroundColor(color);

        Window window = getWindow();
        Edges.bars(window, color, color);
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(color));

        // Keep the navigation area opaque and theme-matched. No edge-to-edge/Insets
        // startup configuration is used, preserving the stable 0.1.24 safe area.
        if (Build.VERSION.SDK_INT >= 28) {
            window.setNavigationBarDividerColor(color);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            window.setNavigationBarContrastEnforced(false);
        }
        setLightSystemBars(isLightColor(color));
    }

    private void openWhatsAppBottom() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(WspScrollService.TARGET);
        if (launch == null) {
            Toast.makeText(this, "WhatsApp Business no está instalado en este celular.", Toast.LENGTH_LONG).show();
            return;
        }
        if (!WspScrollService.ready()) {
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Activar “Bajar al final”")
                    .setMessage("DEZGRE necesita el permiso de accesibilidad para deslizar tu lista de chats cuando tú toques el botón. No guarda ni envía lo que aparece en pantalla.\n\n1. Toca Accesibilidad y activa “DEZGRE · Bajar al final”.\n2. Si Android dice “Ajuste restringido”, toca Ajustes de la app, abre los tres puntos y elige “Permitir ajustes restringidos”. Luego repite el paso 1.")
                    .setPositiveButton("Accesibilidad", (d, w) -> startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                    .setNeutralButton("Ajustes de la app", (d, w) -> startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Cancelar", null)
                    .show();
            return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(launch);
        WspScrollService.start();
    }

    private boolean handleNavigation(Uri uri) {
        if (uri != null && "dezgre".equalsIgnoreCase(uri.getScheme()) && "pay".equalsIgnoreCase(uri.getHost()) && "/setup".equals(uri.getPath())) {
            startActivity(new Intent(this, PaySetupActivity.class));
            return true;
        }
        if (uri != null && "dezgre".equalsIgnoreCase(uri.getScheme()) && "sms".equalsIgnoreCase(uri.getHost()) && "/setup".equals(uri.getPath())) {
            startActivity(new Intent(this, SmsPairingActivity.class).putExtra("sms_setup_only", true));
            return true;
        }

        if (uri != null && "dezgre".equalsIgnoreCase(uri.getScheme()) && "whatsapp".equalsIgnoreCase(uri.getHost()) && "/bottom".equals(uri.getPath())) {
            openWhatsAppBottom();
            return true;
        }

        if (uri != null && "dezgre".equalsIgnoreCase(uri.getScheme()) && "store".equalsIgnoreCase(uri.getHost()) && "/switch".equals(uri.getPath())) {
            switchStore(uri.getQueryParameter("id"));
            return true;
        }
        if (uri != null && "dezgre".equalsIgnoreCase(uri.getScheme()) && "session".equalsIgnoreCase(uri.getHost()) && "/logout".equals(uri.getPath())) {
            logoutSession();
            return true;
        }

        if (uri == null) return false;
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if ("dezgre".equals(scheme)
                && "sms".equalsIgnoreCase(uri.getHost())
                && "/pair/scan".equals(uri.getPath())) {
            try {
                startActivity(new Intent(this, SmsPairingActivity.class));
            } catch (Exception ignored) {
                Toast.makeText(this, "No se pudo abrir el escáner SMS.", Toast.LENGTH_LONG).show();
            }
            return true;
        }
        if ("http".equals(scheme) || "https".equals(scheme)) {
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
            if ("wa.me".equals(host) || host.endsWith(".whatsapp.com") || host.endsWith("maps.google.com")) {
                return openExternal(uri);
            }
            return false;
        }
        if ("tel".equals(scheme) || "mailto".equals(scheme) || "geo".equals(scheme)
                || "whatsapp".equals(scheme) || "intent".equals(scheme)) {
            return openExternal(uri);
        }
        return false;
    }

    /** Solo la página propia del panel puede pedir estas dos acciones. */
    private boolean panelIsOwn() {
        String current = webView == null ? null : webView.getUrl();
        return current != null && current.startsWith("https://");
    }

    private void switchStore(String rawId) {
        long storeId;
        try { storeId = Long.parseLong(rawId == null ? "" : rawId); }
        catch (NumberFormatException ignored) { return; }
        if (storeId <= 0 || sessionBusy || !panelIsOwn()) return;
        sessionBusy = true;
        showPreload();
        startAccessHold();
        PanelSession.switchStore(this, sessionApi(), storeId, new PanelSession.Done() {
            @Override public void ok(String accessUrl) {
                sessionBusy = false;
                if (webView == null) return;
                clearHistoryOnFinish = true;
                webView.loadUrl(accessUrl);
            }
            @Override public void fail(String message) {
                sessionBusy = false;
                dismissPreload(true);
                Toast.makeText(PanelWebActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void logoutSession() {
        if (sessionBusy || !panelIsOwn()) return;
        sessionBusy = true;
        showPreload();
        PanelSession.logout(this, sessionApi(), new PanelSession.Done() {
            @Override public void ok(String ignored) {
                goToNativeStart();
            }
            @Override public void fail(String message) {
                sessionBusy = false;
                dismissPreload(true);
                Toast.makeText(PanelWebActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private ApiClient sessionApi() {
        if (sessionApiClient == null) sessionApiClient = new ApiClient();
        return sessionApiClient;
    }

    private boolean openExternal(Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            startActivity(intent);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void download(String url, String userAgent, String contentDisposition, String mimeType) {
        if (url == null || !isHttpsUrl(url)) {
            Toast.makeText(this, "La descarga no usa una conexión segura.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            String fileName = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setTitle(fileName);
            request.setDescription("Descarga de DEZGRE");
            request.setMimeType(mimeType);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, fileName);
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null && !cookies.isEmpty()) request.addRequestHeader("Cookie", cookies);
            if (userAgent != null && !userAgent.isEmpty()) request.addRequestHeader("User-Agent", userAgent);
            DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (manager == null) throw new IllegalStateException("Download manager unavailable");
            manager.enqueue(request);
            Toast.makeText(this, "Descargando " + fileName, Toast.LENGTH_SHORT).show();
        } catch (Exception error) {
            Toast.makeText(this, "No se pudo iniciar la descarga.", Toast.LENGTH_LONG).show();
        }
    }

    private boolean isHttpsUrl(String value) {
        try {
            Uri uri = Uri.parse(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().trim().isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isLightColor(int color) {
        double luminance = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255d;
        return luminance > 0.62d;
    }

    private void setLightSystemBars(boolean light) {
        if (Build.VERSION.SDK_INT < 23) return;
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        if (light) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) {
            if (light) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_CHOOSER_REQUEST || fileChooserCallback == null) return;
        Uri[] result = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
        fileChooserCallback.onReceiveValue(result);
        fileChooserCallback = null;
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            DezgreWidgets.remember(this, webView.getUrl());
            CookieManager.getInstance().flush();
            DezgreWidgets.refresh(this);
        }
        if (webView != null) {
            webView.onPause();
            webView.pauseTimers();
        }
        smsHandler.removeCallbacks(smsHeartbeat);
        if(payForeground.get()==this)payForeground.clear();
        payHandler.removeCallbacks(payPoll);
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        CookieManager.getInstance().flush();
        // El ícono se cambia al salir de la app, para no interrumpir lo que se está haciendo.
        if (!isChangingConfigurations() && fileChooserCallback == null) AppIcons.apply(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        alive = new java.lang.ref.WeakReference<>(this);
        if (webView != null) webView.post(this::openNotice);
        payForeground=new java.lang.ref.WeakReference<>(this);
        PayNotificationListener.requestRefresh(this);
        payHandler.removeCallbacks(payPoll);payHandler.post(payPoll);
        if (new SecureSmsGatewayStore(this).isPaired() && !SmsNativeSentSync.hasReadPermission(this)) {
            android.content.SharedPreferences permissions=getSharedPreferences("sms_native_sync_permissions",MODE_PRIVATE);
            if (!permissions.getBoolean("asked_read_sms",false)) {
                permissions.edit().putBoolean("asked_read_sms",true).apply();
                requestPermissions(new String[]{android.Manifest.permission.READ_SMS},6204);
            }
        }
        smsHandler.removeCallbacks(smsHeartbeat);
        smsHandler.post(smsHeartbeat);
        if (webView != null) {
            webView.resumeTimers();
            webView.onResume();
            announceSystemTheme();
            synchronizePanelTheme(webView, false);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==6204) {
            SmsGatewayRuntime.heartbeat(getApplicationContext(),new SecurePushStore(this).loadPushToken());
            if(!SmsNativeSentSync.hasReadPermission(this))Toast.makeText(this,
                    "Autoriza leer SMS para sincronizar los enviados desde la app de mensajes.",Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (sessionApiClient != null) sessionApiClient.shutdown();
        smsHandler.removeCallbacks(smsHeartbeat);
        if (fileChooserCallback != null) {
            fileChooserCallback.onReceiveValue(null);
            fileChooserCallback = null;
        }
        if (webView != null) {
            webView.removeJavascriptInterface("DEZGRENativeTheme");
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            webView.destroy();
            webView = null;
        }
        if(payForeground.get()==this)payForeground.clear();
        payHandler.removeCallbacks(payPoll);
        super.onDestroy();
    }
}

