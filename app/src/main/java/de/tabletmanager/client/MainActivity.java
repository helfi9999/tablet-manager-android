package de.tabletmanager.client;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceError;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.HttpURLConnection;
import java.security.SecureRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class MainActivity extends Activity {
    private static final int API_PORT = 8765;
    private static final String VERSION = "0.3.10";
    private static final int CAMERA_PERMISSION = 240;
    private static final int BOOT_NOTIFICATION_PERMISSION = 241;
    private static final int EXPORT_DIAGNOSTICS = 242;
    private SharedPreferences prefs;
    private String token;
    private DashboardWebView web;
    private WebDisplayPolicy.Settings webDisplay;
    private String originalUserAgent;
    private boolean webDisplayDialogOpen;
    private LinearLayout toolbar;
    private FrameLayout root;
    private View blank;
    private TextView statusLabel;
    private Button homeButton;
    private TextView cameraIndicator;
    private CameraMonitor cameraMonitor;
    private boolean wakeTestPreparing;
    private boolean autoSleepRequested,autoSleepArmed,autoSleepBlocked;
    private String autoSleepStatus="Bereit";
    private final Runnable resumeCameraAfterTest=()->refreshCamera();
    private TextToSpeech tts;
    private boolean ttsReady;
    private boolean settingsOpen;
    private boolean blanked;
    private long blankedAt=-1;
    private int brightness = 60;
    private boolean fullscreen;
    private LocalApiServer api;
    private InetAddress boundAddress;
    private Network boundNetwork,startingNetwork;
    private final RestRecoveryPolicy restRecovery=new RestRecoveryPolicy();
    private boolean resumed;
    private int apiGeneration;
    private boolean apiStarting;
    private long apiStartedAt=-1L;
    private String apiHealth="idle",diagnosticCameraState="",diagnosticVisState="";
    private long lastBindErrorAt=-1;
    private Boolean diagnosticWifi;
    private Network selectedWifi;
    private String wifiSelection="";
    private long nextHeartbeat;
    private InetAddress startingAddress;
    private String pendingBootUrl;
    private final VisRecoveryPolicy visRecovery=new VisRecoveryPolicy();
    private Network recoveryNetwork;
    private boolean recoveryProbeRunning;
    private long nextRecoveryProbeAt;
    private long recoveryLoadingUntil;

    private boolean requestBootNotification;
    private static final String AUTO_UPDATE_CHECK = "autoUpdateCheck";
    private boolean updateRunning;
    private boolean destroyed;
    private long lastUpdateAttempt = -1;
    private long lastUpdateCheck = 0;
    private String latestVersion;
    private String updateStatus = "notChecked";
    private Button updatesButton, updateDownloadButton, updateCheckButton;
    private TextView updateDialogStatus;
    private final Handler networkHandler=new Handler(Looper.getMainLooper());
    private final Runnable networkWatch=new Runnable() {
        @Override public void run() {
            if(destroyed||(!resumed&&!autoSleepArmed))return;
            if(resumed){
                ensureScreenAwake();
                retryConnectivity();
                checkVisRecovery();
                maybeCheckUpdate(false);
            }else if(apiAvailable()&&prefs.getBoolean("apiEnabled",false))startApi();
            recordHealthChanges();
            networkHandler.postDelayed(this,5000L);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ClientDiagnostics.init(this);
        ClientDiagnostics.record("Activity created; version "+VERSION);
        prefs = getSharedPreferences(StartupPolicy.PREFS_NAME, MODE_PRIVATE);
        token = prefs.getString("token", "");
        if (!TokenPolicy.valid(token)) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            token = Base64.encodeToString(bytes, Base64.NO_WRAP | Base64.NO_PADDING | Base64.URL_SAFE);
            prefs.edit().putString("token", token).apply();
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        makeUi();
        if(prefs.getBoolean(StartupPolicy.FULLSCREEN,false))setFullscreen(true);
        cameraMonitor = new CameraMonitor(eventAt -> runOnUiThread(() -> onCameraMotion(eventAt)));
        applyBrightness(BrightnessPolicy.clampVisible(prefs.getInt("brightness", 60)));
        tts = new TextToSpeech(this, status -> ttsReady = status == TextToSpeech.SUCCESS);
        String url = prefs.getString("startUrl", "");
        resetVisRecovery(isWebUrl(url)?url:null);
        if (isWebUrl(url)) {
            boolean fromBoot=getIntent()!=null&&getIntent().getBooleanExtra(StartupPolicy.FROM_BOOT,false);
            if(StartupPolicy.waitForWifi(fromBoot,wifiAddress()!=null)) {
                pendingBootUrl=url;
                web.loadDataWithBaseURL(null,"<html><body style='background:#f5f7fb;color:#143962;font-family:sans-serif;padding:32px'><h2>Tablet Manager</h2><p>Warte auf WLAN …</p></body></html>","text/html","UTF-8",null);
            } else web.loadUrl(url);
        }
        else web.loadDataWithBaseURL(null, "<html><body style='background:#f5f7fb;color:#143962;font-family:sans-serif;padding:32px'><h2>Tablet Manager Client</h2><p>Öffne Einstellungen und gib die URL deiner ioBroker-Visualisierung ein.</p></body></html>", "text/html", "UTF-8", null);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private TextView text(String value, int size) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(Color.rgb(20, 57, 98));
        v.setTextSize(size);
        return v;
    }
    private Button button(String text, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(action);
        return b;
    }

    private void makeUi() {
        root = new FrameLayout(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.VERTICAL);
        toolbar.setPadding(dp(12), dp(6), dp(12), dp(6));
        toolbar.setBackgroundColor(Color.rgb(239, 244, 250));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Tablet Manager", 19);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(button("Einstellungen", v -> settings()));
        updatesButton=button("Updates",v -> showUpdates());
        row.addView(updatesButton);
        row.addView(button("Vollbild", v -> setFullscreen(true)));
        toolbar.addView(row);
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusLabel = text("Lokale Steuerung aus", 13);
        statusRow.addView(statusLabel,new LinearLayout.LayoutParams(0,-2,1));
        homeButton = button("Startseite öffnen", v -> openStartPage());
        homeButton.setContentDescription("Gespeicherte VIS-Startseite öffnen");
        refreshHomeButton();
        statusRow.addView(homeButton);
        statusRow.addView(button("Darstellung",v -> showWebDisplay()));
        toolbar.addView(statusRow);
        page.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        web = new DashboardWebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true); // Required for VIS dashboards; load trusted LAN pages only.
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setAllowFileAccessFromFileURLs(false);
        ws.setAllowUniversalAccessFromFileURLs(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        ws.setJavaScriptCanOpenWindowsAutomatically(false);
        ws.setSupportMultipleWindows(false);
        originalUserAgent=ws.getUserAgentString();
        WebDisplayPolicy.Settings initial=readWebDisplay();
        applyWebDisplay(null,initial);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap favicon) {
                super.onPageStarted(view,url,favicon);
                visRecovery.pageStarted(url);
                recoveryLoadingUntil=SystemClock.elapsedRealtime()+15000L;
                // Only full main-document navigation triggers this callback, not VIS hash routes.
                if(webDisplay!=null&&webDisplay.reset&&isWebUrl(url))view.setInitialScale(webDisplay.initialScale);
            }
            @Override public void onPageCommitVisible(WebView view,String url) {
                super.onPageCommitVisible(view,url);
                recoveryLoadingUntil=0;
                if(webDisplay!=null&&webDisplay.lock&&isWebUrl(url))web.applyDocumentLock();
            }
            @Override public void onPageFinished(WebView view,String url) {
                super.onPageFinished(view,url);
                recoveryLoadingUntil=0;
                if(webDisplay!=null&&webDisplay.lock&&isWebUrl(url))web.applyDocumentLock();
            }
            @Override public void doUpdateVisitedHistory(WebView view,String url,boolean isReload) {
                super.doUpdateVisitedHistory(view,url,isReload);
                visRecovery.observe(url);
            }
            @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error) {
                super.onReceivedError(view,request,error);
                if(request.isForMainFrame()) {
                    recoveryLoadingUntil=0;
                    int code=error.getErrorCode();
                    ClientDiagnostics.record("VIS main frame error code="+code);
                    boolean transientError=code==ERROR_HOST_LOOKUP||code==ERROR_CONNECT||
                        code==ERROR_TIMEOUT||code==ERROR_IO||code==ERROR_UNKNOWN;
                    visRecovery.mainError(request.getUrl().toString(),transientError?
                        VisRecoveryPolicy.Result.UNAVAILABLE:VisRecoveryPolicy.Result.BLOCKED);
                }
            }
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest request,WebResourceResponse error) {
                super.onReceivedHttpError(view,request,error);
                if(request.isForMainFrame()) {
                    recoveryLoadingUntil=0;
                    ClientDiagnostics.record("VIS main frame HTTP status="+error.getStatusCode());
                    visRecovery.mainError(request.getUrl().toString(),VisRecoveryPolicy.httpResult(error.getStatusCode()));
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isWebUrl(request.getUrl().toString());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !isWebUrl(url);
            }
            // Default SSL behavior remains fail-closed. No JavaScript bridge is exposed.
        });
        page.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        blank = new View(this);
        blank.setBackgroundColor(Color.BLACK);
        blank.setContentDescription("Bildschirm ausgeblendet. Tippen zum Einblenden.");
        blank.setOnClickListener(v -> setBlank(false));
        blank.setVisibility(View.GONE);
        root.addView(blank, new FrameLayout.LayoutParams(-1, -1));
        cameraIndicator = text("Kamera freigegeben", 11);
        cameraIndicator.setTextColor(Color.WHITE);
        cameraIndicator.setBackgroundColor(Color.argb(200,20,57,98));
        cameraIndicator.setPadding(dp(6),dp(3),dp(6),dp(3));
        cameraIndicator.setVisibility(View.GONE);
        FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);
        badge.setMargins(dp(4),dp(4),dp(4),dp(4));
        root.addView(cameraIndicator,badge);
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                if (!fullscreen && !blanked) v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                else v.setPadding(0,0,0,0);
                return insets;
            });
            root.requestApplyInsets();
        }
    }

    private static boolean isWebUrl(String value) {
        if (value == null || value.length() > 4096 || value.isEmpty() || java.util.regex.Pattern.compile("[\\s\\p{Cntrl}]").matcher(value).find()) return false;
        try {
            Uri u = Uri.parse(value);
            String scheme = u.getScheme();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                && u.getHost() != null && !u.getHost().isEmpty() && u.getUserInfo() == null;
        } catch (Exception e) { return false; }
    }

    private void refreshHomeButton() {
        if(homeButton!=null)homeButton.setEnabled(isWebUrl(prefs.getString("startUrl","")));
    }

    private void openStartPage() {
        String address=prefs.getString("startUrl","");
        if(!isWebUrl(address))return;
        pendingBootUrl=null;
        resetVisRecovery(address);
        web.loadUrl(address);
    }

    private WebDisplayPolicy.Settings readWebDisplay() {
        WebDisplayPolicy.Settings d=WebDisplayPolicy.defaults();
        int scale=prefs.getInt("webInitialScale",d.initialScale);
        int font=prefs.getInt("webTextZoom",d.textZoom);
        return new WebDisplayPolicy.Settings(prefs.getBoolean("webZoomEnabled",d.zoom),
            prefs.getBoolean("webOverview",d.overview),prefs.getBoolean("webWideViewport",d.wide),
            WebDisplayPolicy.validScale(scale)?scale:d.initialScale,WebDisplayPolicy.validText(font)?font:d.textZoom,
            prefs.getBoolean("webDesktopMode",d.desktop),prefs.getBoolean("webResetZoom",d.reset),prefs.getBoolean("webPositionLock",d.lock));
    }

    private void applyWebDisplay(WebDisplayPolicy.Settings previous,WebDisplayPolicy.Settings next) {
        WebSettings ws=web.getSettings();
        // Keep all existing navigation, network and WebView security restrictions intact.
        webDisplay=next;
        if(previous==null||WebDisplayPolicy.effectiveZoom(previous)!=WebDisplayPolicy.effectiveZoom(next)) {
            boolean zoom=WebDisplayPolicy.effectiveZoom(next);
            ws.setSupportZoom(zoom);
            ws.setBuiltInZoomControls(zoom);
            ws.setDisplayZoomControls(false);
        }
        if(previous==null||previous.lock!=next.lock)web.setPositionLocked(next.lock);
        if(previous==null||previous.wide!=next.wide)ws.setUseWideViewPort(next.wide);
        if(previous==null||previous.overview!=next.overview)ws.setLoadWithOverviewMode(next.overview);
        if(previous==null||previous.textZoom!=next.textZoom)ws.setTextZoom(next.textZoom);
        if(WebDisplayPolicy.initialScaleChanged(previous,next))web.setInitialScale(next.initialScale);
        if(previous==null||previous.desktop!=next.desktop) {
            String ua=WebDisplayPolicy.userAgent(originalUserAgent,next.desktop);
            if(ua!=null&&!ua.equals(ws.getUserAgentString()))ws.setUserAgentString(ua);
        }
    }

    private Switch addDisplaySwitch(LinearLayout content,String title,String description,boolean checked) {
        Switch sw=new Switch(this);
        sw.setText(title);sw.setChecked(checked);
        content.addView(sw);
        content.addView(text(description,13));
        return sw;
    }

    private EditText addDisplayNumber(LinearLayout content,String title,String description,int value) {
        content.addView(text(title,15));
        EditText field=new EditText(this);
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        field.setText(Integer.toString(value));
        content.addView(field);
        content.addView(text(description,13));
        return field;
    }

    private static int displayNumber(EditText field) {
        try{return Integer.parseInt(field.getText().toString().trim());}
        catch(NumberFormatException e){return -1;}
    }

    private void showWebDisplay() {
        if(webDisplayDialogOpen||settingsOpen)return;
        webDisplayDialogOpen=true;
        WebDisplayPolicy.Settings current=webDisplay;
        ScrollView scroll=new ScrollView(this);
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22),dp(10),dp(22),dp(12));
        scroll.addView(content);
        Switch zoom=addDisplaySwitch(content,"Fingerzoom ermöglichen",
            "Mit zwei Fingern zoomen, soweit die VIS und WebView dies unterstützen.",current.zoom);
        Switch overview=addDisplaySwitch(content,"An Bildschirmbreite anpassen",
            "Übersichtsmodus für breite Webseiten. Am besten mit weitem Ansichtsbereich und Startskalierung 0.",current.overview);
        Switch wide=addDisplaySwitch(content,"Weiter Ansichtsbereich",
            "HTML-Viewport verwenden oder eine breite Webseite darstellen.",current.wide);
        EditText scale=addDisplayNumber(content,"Startskalierung (%)",
            "0 = WebView-Automatik; 10–300 % = anfängliche Seitenskalierung. Zum Beispiel 20 %.",current.initialScale);
        EditText font=addDisplayNumber(content,"Schriftgröße (%)",
            "50–200 %. 100 % ist die normale Schriftgröße; unabhängig von der Seitenskalierung.",current.textZoom);
        Switch desktop=addDisplaySwitch(content,"Desktop-Ansicht anfordern",
            "Die Webseite erhält eine Desktop-Browserkennung; responsive Webseiten können dennoch mobil bleiben.",current.desktop);
        Switch reset=addDisplaySwitch(content,"Startzoom bei neuem Seitenaufruf",
            "Experimentell: Startskalierung beim Laden eines neuen Dokuments erneut anwenden. VIS-Ansichtswechsel per # zählen nicht dazu.",current.reset);
        Switch lock=addDisplaySwitch(content,"VIS-Position fixieren",
            "Äußeren Webseitenbereich oben links fixieren, auch bei Wischbewegungen. Fingerzoom ist aus. Schaltflächen, Schieberegler und interne Widget-Scrollbereiche bleiben bedienbar. Inhalte außerhalb des sichtbaren Ausschnitts können abgeschnitten sein.",current.lock);
        zoom.setEnabled(!current.lock);
        lock.setOnCheckedChangeListener((view,checked)->zoom.setEnabled(!checked));
        content.addView(text("Alle Werte gelten nur für dieses Tablet und werden gespeichert. Layoutänderungen laden die gerade angezeigte Seite erneut. Die VIS-Webseite und die Android-WebView-Version können die Zoomwirkung begrenzen.",13));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("VIS-Darstellung").setView(scroll)
            .setNegativeButton("Abbrechen",null).setNeutralButton("Standardwerte",null)
            .setPositiveButton("Speichern",null).create();
        dialog.setOnDismissListener(d -> webDisplayDialogOpen=false);
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                WebDisplayPolicy.Settings def=WebDisplayPolicy.defaults();
                zoom.setChecked(def.zoom);overview.setChecked(def.overview);wide.setChecked(def.wide);
                scale.setText(Integer.toString(def.initialScale));font.setText(Integer.toString(def.textZoom));
                desktop.setChecked(def.desktop);reset.setChecked(def.reset);
                lock.setChecked(def.lock);zoom.setEnabled(!def.lock);
                scale.setError(null);font.setError(null);
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                int newScale=displayNumber(scale),newText=displayNumber(font);
                if(!WebDisplayPolicy.validScale(newScale)) {
                    scale.setError("0 oder 10–300 eingeben");scale.requestFocus();return;
                }
                if(!WebDisplayPolicy.validText(newText)) {
                    font.setError("50–200 eingeben");font.requestFocus();return;
                }
                WebDisplayPolicy.Settings next=new WebDisplayPolicy.Settings(zoom.isChecked(),overview.isChecked(),wide.isChecked(),
                    newScale,newText,desktop.isChecked(),reset.isChecked(),lock.isChecked());
                WebDisplayPolicy.Settings previous=webDisplay;
                boolean reload=WebDisplayPolicy.requiresReload(previous,next);
                String page=web.getUrl();
                prefs.edit().putBoolean("webZoomEnabled",next.zoom).putBoolean("webOverview",next.overview)
                    .putBoolean("webWideViewport",next.wide).putInt("webInitialScale",next.initialScale)
                    .putInt("webTextZoom",next.textZoom).putBoolean("webDesktopMode",next.desktop)
                    .putBoolean("webResetZoom",next.reset).putBoolean("webPositionLock",next.lock).apply();
                applyWebDisplay(previous,next);
                dialog.dismiss();
                if(reload&&isWebUrl(page))reloadDashboard();
            });
        });
        dialog.show();
    }

    private void settings() {
        if (settingsOpen) return;
        settingsOpen = true;
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(10), dp(22), dp(12));
        scroll.addView(content);
        content.addView(text("VIS / VIS-2 Startadresse", 15));
        EditText url = new EditText(this);
        url.setSingleLine(true);
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint("http://iobroker:8082/...");
        url.setText(prefs.getString("startUrl",""));
        content.addView(url);
        Switch bootStart=new Switch(this);
        bootStart.setText("Nach Tablet-Neustart starten");
        bootStart.setChecked(prefs.getBoolean(StartupPolicy.AUTO_START,false));
        content.addView(bootStart);
        content.addView(text(StartupPolicy.directLaunch(Build.VERSION.SDK_INT)
            ?"Auf Android 7–9 versucht die App nach dem Entsperren automatisch zu starten. Je nach Hersteller kann eine Start-Benachrichtigung als Rückfall erscheinen."
            :"Android 10 und neuer: Nach dem Neustart erscheint bei erlaubten Benachrichtigungen ein Hinweis zum Antippen; Android beschränkt einen direkten Hintergrundstart.",13));
        Switch startFullscreen=new Switch(this);
        startFullscreen.setText("Beim App-Start im Vollbild öffnen");
        startFullscreen.setChecked(prefs.getBoolean(StartupPolicy.FULLSCREEN,false));
        content.addView(startFullscreen);
        content.addView(text("Die Vollbild-Einstellung gilt beim nächsten App-Start. Mit der Zurück-Taste kannst du Vollbild verlassen.",13));
        Switch recoverVis=new Switch(this);
        recoverVis.setText("VIS nach Verbindungsausfall wiederherstellen");
        recoverVis.setChecked(prefs.getBoolean(VisRecoveryPolicy.ENABLED,false));
        content.addView(recoverVis);
        content.addView(text("Prüft die eingestellte VIS-Webadresse etwa alle 10 Sekunden über WLAN. Nach einem Ausfall oder mindestens 60 Sekunden physischem Display-Aus wird die zuletzt geöffnete VIS-Ansicht bei erreichbarem Webserver neu geladen.",13));
        content.addView(text("VIS-Verbindungsstatus: "+recoveryStatusText(visRecovery.status()),13));
        Switch enabled = new Switch(this);
        enabled.setText("Lokale REST-Steuerung erlauben");
        enabled.setChecked(prefs.getBoolean("apiEnabled", false));
        content.addView(enabled);
        Switch remoteSettings=new Switch(this);
        remoteSettings.setText("Fernkonfiguration über ioBroker erlauben");
        remoteSettings.setChecked(prefs.getBoolean(RemoteSettingsPolicy.ALLOWED,false));
        remoteSettings.setEnabled(enabled.isChecked());
        enabled.setOnCheckedChangeListener((view,checked)->remoteSettings.setEnabled(checked));
        content.addView(remoteSettings);
        content.addView(text("Erlaubt dem verbundenen ioBroker, VIS-Adresse, Darstellung, Kameraempfindlichkeit und Startoptionen zu ändern. Token und Berechtigungen bleiben lokal.",13));
        Switch remoteDiagnostics=new Switch(this);
        remoteDiagnostics.setText("Diagnoseabruf über ioBroker erlauben");
        remoteDiagnostics.setChecked(prefs.getBoolean(DiagnosticPolicy.REMOTE_ALLOWED,false));
        remoteDiagnostics.setEnabled(enabled.isChecked());
        content.addView(remoteDiagnostics);
        content.addView(text("Erlaubt dem authentifizierten ioBroker den Abruf der letzten 300 lokalen Diagnoseeinträge, auch während eines eigenen Display-Aus-Zyklus. Nur im geschützten WLAN. Standard: aus.",13));
        Switch cameraEnabled = new Switch(this);
        cameraEnabled.setText("Frontkamera: Bewegung und relative Helligkeit");
        cameraEnabled.setChecked(prefs.getBoolean("cameraEnabled",false));
        content.addView(cameraEnabled);
        Switch localWake = new Switch(this);
        localWake.setText("Bei Bewegung direkt einblenden");
        localWake.setChecked(prefs.getBoolean("localWakeEnabled",false));
        localWake.setEnabled(cameraEnabled.isChecked());
        content.addView(localWake);
        Switch physicalSleep=new Switch(this);
        physicalSleep.setText("Display vollständig ausschalten (experimentell)");
        physicalSleep.setChecked(prefs.getBoolean(AutoSleepPolicy.ENABLED,false));
        physicalSleep.setEnabled(cameraEnabled.isChecked()&&localWake.isChecked());
        cameraEnabled.setOnCheckedChangeListener((view,checked)->{
            localWake.setEnabled(checked);
            physicalSleep.setEnabled(checked&&localWake.isChecked());
            if(!checked)physicalSleep.setChecked(false);
        });
        localWake.setOnCheckedChangeListener((view,checked)->{
            physicalSleep.setEnabled(checked&&cameraEnabled.isChecked());
            if(!checked)physicalSleep.setChecked(false);
        });
        content.addView(physicalSleep);
        Switch remotePhysicalSleep=new Switch(this);
        remotePhysicalSleep.setText("Display-Aus-Fernkonfiguration erlauben");
        remotePhysicalSleep.setChecked(prefs.getBoolean(AutoSleepPolicy.REMOTE_ALLOWED,false));
        Runnable refreshRemoteSleep=()->remotePhysicalSleep.setEnabled(enabled.isChecked()&&remoteSettings.isChecked());
        enabled.setOnCheckedChangeListener((view,checked)->{
            remoteSettings.setEnabled(checked);
            remoteDiagnostics.setEnabled(checked);
            if(!checked)remoteDiagnostics.setChecked(false);
            refreshRemoteSleep.run();
        });
        remoteSettings.setOnCheckedChangeListener((view,checked)->refreshRemoteSleep.run());
        refreshRemoteSleep.run();
        content.addView(remotePhysicalSleep);
        content.addView(text("Optionale separate Freigabe: ioBroker darf den experimentellen Display-Aus-Modus ändern. "
            +"Bei aktivem Modus kann die Kamera auch bei ausgeschaltetem Bildschirm arbeiten. "
            +"Kamera-, Benachrichtigungs- und Displaysperren-Einstellungen bleiben lokal. Standard: aus.",13));
        content.addView(text("Für fest installierte Tablets: Android-Bildschirmtimeout auf 15 Sekunden stellen, "
            +"Displaysperre ohne PIN/Wischgeste und Benachrichtigungen erlauben. Die Kamera bleibt beim Display-Aus aktiv "
            +"und kann das Gerät bei Bewegung aufwecken. Keine Speicherung von Bildern. "
            +"Benachrichtigung zum Stoppen; hoher Stromverbrauch möglich. Bei Fehlern wird die VIS eingeblendet. "
            +"Maximal 12 Stunden je Abschaltzyklus. Standard: aus.",13));
        content.addView(text("Schwarzbild-Modus: Android-Bildschirmtimeout möglichst auf Nie stellen, wenn das Tablet trotz App-Bildschirmschutz einschläft. Nur für echtes Display-Aus den kurzen Timeout verwenden.",13));
        content.addView(text("Display-Aus-Status: "+autoSleepStatus+" · Android-Timeout: "+(screenTimeout()/1000)+" s",13));
        content.addView(text("Die App blendet ihre schwarze Anzeige bei neuer Bewegung direkt ein, ohne auf ioBroker zu warten. Physisches Aufwecken ist nur mit der zusätzlichen Display-Aus-Option möglich.",13));
        content.addView(text("Die normale Kameraüberwachung läuft nur in der geöffneten App. Ausnahmen: freiwilliger Aufwecktest und aktivierter Display-Aus-Modus mit sichtbarer Benachrichtigung. Es werden keine Bilder, Videos oder Audiodaten gespeichert oder übertragen. Nur relative Helligkeit und Bewegung werden an ioBroker gemeldet. Die Kamera kann den Stromverbrauch erhöhen.",13));
        content.addView(text("Bewegungsempfindlichkeit (1–100)",15));
        SeekBar sensitivity = new SeekBar(this);
        sensitivity.setMax(99);
        sensitivity.setProgress(Math.max(0,Math.min(99,prefs.getInt("cameraSensitivity",50)-1)));
        TextView sensitivityValue = text(String.valueOf(sensitivity.getProgress()+1),13);
        sensitivity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar,int progress,boolean user) {sensitivityValue.setText(String.valueOf(progress+1));}
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        content.addView(sensitivity);
        content.addView(sensitivityValue);
        content.addView(text("Kamerastatus: "+cameraSnapshot().status,13));
        content.addView(text("Experimenteller Teclast-Aufwecktest: prüft die Frontkamera bei echtem Display-Aus. "
            +"Keine automatische Abschaltung, keine Geräteadministratorrechte. Der Test endet spätestens nach etwa 65 Sekunden. "
            +"Benachrichtigung zum Stoppen; Ein-/Aus-Taste bleibt jederzeit verfügbar. Nutzt die bereits gespeicherten Kameraeinstellungen.",13));
        content.addView(text("Letzter Aufwecktest: "+prefs.getString(WakeTestService.RESULT,"noch nicht getestet"),13));
        InetAddress local = wifiAddress();
        content.addView(text("WLAN-Adresse: " + (local == null ? "Kein WLAN" : local.getHostAddress()) + ":" + API_PORT, 14));
        content.addView(text("API-Token (privat halten)", 15));
        TextView secret = text(token, 14);
        secret.setTextIsSelectable(true);
        content.addView(secret);
        content.addView(text("Vorhandenen API-Token übernehmen (optional)",15));
        EditText replacement=new EditText(this);
        replacement.setSingleLine(true);
        replacement.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        replacement.setHint("Leer lassen: aktuellen Token behalten");
        content.addView(replacement);
        content.addView(text("Nur beim einmaligen Signaturwechsel oder einer bewussten Token-Änderung ausfüllen. Niemals an Dritte senden.",13));
        content.addView(button("Token kopieren", v -> {
            ClipboardManager cm = (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Tablet Manager API-Token", token));
            Toast.makeText(this, "Token kopiert – vertraulich behandeln", Toast.LENGTH_SHORT).show();
        }));
        content.addView(button("Lokales Diagnoseprotokoll",v->showDiagnostics()));
        content.addView(button("Diagnose als Textdatei speichern",v->exportDiagnostics()));
        content.addView(text("Die API verwendet HTTP über WLAN. Keine Portfreigaben ins Internet; nur im geschützten Netz nutzen. Vollbild ist kein gesperrter Kiosk-Modus.", 13));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Geräteeinstellungen").setView(scroll)
            .setNegativeButton("Abbrechen", null).setPositiveButton("Speichern", null).create();
        content.addView(button("Kamera-Aufwecktest starten",v->{
            dialog.dismiss();
            startWakeTest();
        }));
        dialog.setOnDismissListener(d -> settingsOpen = false);
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String address = url.getText().toString().trim();
            if (!address.isEmpty() && !isWebUrl(address)) {
                url.setError("Gültige HTTP- oder HTTPS-Adresse eingeben");
                return;
            }
            String imported=replacement.getText().toString().trim();
            if(!imported.isEmpty()&&!TokenPolicy.valid(imported)) {
                replacement.setError("Token: 32–128 Zeichen (A–Z, a–z, 0–9, _ oder -)");
                return;
            }
            boolean tokenChanged=!imported.isEmpty()&&!imported.equals(token);
            if(tokenChanged) {
                stopApi(); // invalidates any existing listener with the previous token
                token=imported;
            }
            boolean bootWasEnabled=prefs.getBoolean(StartupPolicy.AUTO_START,false);
            boolean recoveryWasEnabled=prefs.getBoolean(VisRecoveryPolicy.ENABLED,false);
            String previousStartAddress=prefs.getString("startUrl","");
            boolean usePhysicalSleep=physicalSleep.isChecked()&&cameraEnabled.isChecked()&&localWake.isChecked();
            autoSleepBlocked=false;
            autoSleepStatus="Bereit";
            prefs.edit().putBoolean(AutoSleepPolicy.ENABLED,usePhysicalSleep)
                .putBoolean(AutoSleepPolicy.REMOTE_ALLOWED,enabled.isChecked()&&remoteSettings.isChecked()&&remotePhysicalSleep.isChecked())
                .putBoolean(StartupPolicy.AUTO_START,bootStart.isChecked())
                .putBoolean(StartupPolicy.FULLSCREEN,startFullscreen.isChecked())
                .putBoolean(VisRecoveryPolicy.ENABLED,recoverVis.isChecked())
                .putString("startUrl", address).putBoolean("apiEnabled", enabled.isChecked())
                .putBoolean(RemoteSettingsPolicy.ALLOWED,enabled.isChecked()&&remoteSettings.isChecked())
                .putBoolean(DiagnosticPolicy.REMOTE_ALLOWED,enabled.isChecked()&&remoteDiagnostics.isChecked())
                .putString("token",token).putBoolean("localWakeEnabled",localWake.isChecked())
                .putBoolean("cameraEnabled",cameraEnabled.isChecked()).putInt("cameraSensitivity",sensitivity.getProgress()+1).apply();
            // Preserve the actual VIS view, WebView session and pending boot WLAN recovery
            // when only other settings have changed.
            if(NavigationPolicy.addressChanged(previousStartAddress,address)) {
                pendingBootUrl=null;
                resetVisRecovery(isWebUrl(address)?address:null);
            } else if(recoveryWasEnabled!=recoverVis.isChecked()) {
                String current=web.getUrl();
                resetVisRecovery(isWebUrl(current)?current:address);
            }
            if(NavigationPolicy.loadOnSave(previousStartAddress,address,isWebUrl(address)))web.loadUrl(address);
            refreshHomeButton();
            if(!bootStart.isChecked())BootReceiver.cancelNotification(this);
            requestBootNotification=((bootStart.isChecked()&&!bootWasEnabled)||usePhysicalSleep)&&Build.VERSION.SDK_INT>=33&&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED;
            if (enabled.isChecked()) startApi(); else stopApi();
            dialog.dismiss();
            if (cameraEnabled.isChecked() && checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
                refreshCamera();
                requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_PERMISSION);
            } else {
                refreshCamera();
                maybeRequestBootNotification();
            }
        }));
        dialog.show();
    }

    private void showDiagnostics(){
        String details=ClientDiagnostics.history();
        ScrollView scroll=new ScrollView(this);
        TextView log=text(details.isEmpty()?"Noch keine Einträge":details,12);
        log.setTextIsSelectable(true);
        log.setPadding(dp(16),dp(8),dp(16),dp(8));
        scroll.addView(log);
        new AlertDialog.Builder(this).setTitle("Lokales Diagnoseprotokoll")
            .setView(scroll).setNegativeButton("Schließen",null)
            .setNeutralButton("Löschen",(d,w)->ClientDiagnostics.clear())
            .setPositiveButton("Kopieren",(d,w)->{
                ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("Tablet Manager Diagnostic",details));
                Toast.makeText(this,"Diagnose kopiert",Toast.LENGTH_SHORT).show();
            }).show();
    }
    private void exportDiagnostics(){
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE,"tablet-manager-diagnose.txt");
        try{startActivityForResult(intent,EXPORT_DIAGNOSTICS);}
        catch(android.content.ActivityNotFoundException e){
            Toast.makeText(this,"Keine Dateiauswahl verfügbar",Toast.LENGTH_LONG).show();
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=EXPORT_DIAGNOSTICS||result!=RESULT_OK||data==null||data.getData()==null)return;
        try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
            if(out==null)throw new java.io.IOException("No stream");
            out.write(ClientDiagnostics.history().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Toast.makeText(this,"Diagnose gespeichert",Toast.LENGTH_SHORT).show();
        }catch(Exception e){
            ClientDiagnostics.exception("Diagnostic export failed",e);
            Toast.makeText(this,"Diagnose konnte nicht gespeichert werden",Toast.LENGTH_LONG).show();
        }
    }
    private void ensureScreenAwake(){
        if(resumed&&!autoSleepArmed){
            if((getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)==0){
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                ClientDiagnostics.record("Keep-screen-on flag restored");
            }
        }
    }
    private void recordHealthChanges(){
        boolean wifi=wifiAddress()!=null;
        if(diagnosticWifi==null||diagnosticWifi!=wifi){
            diagnosticWifi=wifi;ClientDiagnostics.record(wifi?"Private Wi-Fi available":"Private Wi-Fi unavailable");
        }
        String camera=cameraSnapshot().status;
        if(!camera.equals(diagnosticCameraState)){
            diagnosticCameraState=camera;ClientDiagnostics.record("Camera "+camera);
        }
        String vis=visRecovery.status();
        if(!vis.equals(diagnosticVisState)){
            diagnosticVisState=vis;ClientDiagnostics.record("VIS recovery "+vis);
        }
        long now=SystemClock.elapsedRealtime();
        if(now>=nextHeartbeat){
            nextHeartbeat=now+300000L;
            ClientDiagnostics.record("Heartbeat: resumed="+resumed+" interactive="+screenInteractive()
                +" blank="+blanked+" armed="+autoSleepArmed+" wifi="+wifi+" REST="+apiHealth+" probe="+restRecovery.probeState()+" statusAgeSec="+restRecovery.statusAgeSeconds(now)+" camera="+camera+" VIS="+vis);
        }
    }
    private void apiHealth(String next){
        if(!next.equals(apiHealth)){
            apiHealth=next;ClientDiagnostics.record("REST "+next);
        }
    }
    private boolean updateAvailable() {
        return "available".equals(updateStatus)&&UpdatePolicy.validVersion(latestVersion)
            &&UpdatePolicy.compare(latestVersion,VERSION)>0;
    }

    private String updateMessage() {
        String message="Installiert: "+VERSION;
        if(latestVersion!=null)message+="\nVeröffentlicht: "+latestVersion;
        switch(updateStatus) {
            case "checking":return message+"\nPrüfe GitHub …";
            case "available":return message+"\nEine neue Version ist verfügbar.";
            case "current":return message+"\nKein neueres veröffentlichtes Update.";
            case "noRelease":return message+"\nNoch keine passende APK unter GitHub Releases.";
            case "error":return message+"\nGitHub nicht erreichbar oder ungültige Antwort. Später erneut prüfen.";
            default:return message+"\nNoch nicht geprüft.";
        }
    }

    private void updateViews() {
        if(updatesButton!=null)updatesButton.setText(updateAvailable()?"Update verfügbar":"Updates");
        if(updateDialogStatus!=null)updateDialogStatus.setText(updateMessage());
        if(updateDownloadButton!=null)updateDownloadButton.setEnabled(updateAvailable());
        if(updateCheckButton!=null)updateCheckButton.setEnabled(!updateRunning);
    }

    private void notifyAvailableUpdate() {
        if(!resumed||!updateAvailable())return;
        if(!latestVersion.equals(prefs.getString("lastUpdateNotice",""))) {
            prefs.edit().putString("lastUpdateNotice",latestVersion).apply();
            Toast.makeText(this,"Tablet Manager Update "+latestVersion+" verfügbar",Toast.LENGTH_LONG).show();
        }
    }

    private void showUpdates() {
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22),dp(10),dp(22),dp(12));
        updateDialogStatus=text(updateMessage(),15);
        content.addView(updateDialogStatus);
        Switch automatic=new Switch(this);
        automatic.setText("Automatisch nach Updates suchen");
        automatic.setChecked(prefs.getBoolean(AUTO_UPDATE_CHECK,false));
        content.addView(automatic);
        content.addView(text("Optional: beim Öffnen und danach höchstens täglich während die App geöffnet ist. Hierfür wird GitHub per HTTPS kontaktiert. Kein API-Token, keine VIS-Adresse und keine Kamera- oder Gerätedaten werden gesendet. GitHub erhält netzbedingt die öffentliche IP-Adresse.",13));
        automatic.setOnCheckedChangeListener((view,checked)->{
            prefs.edit().putBoolean(AUTO_UPDATE_CHECK,checked).apply();
            if(checked)maybeCheckUpdate(false);
        });
        updateCheckButton=button("Jetzt auf GitHub prüfen",v -> maybeCheckUpdate(true));
        content.addView(updateCheckButton);
        updateDownloadButton=button("Signierte APK herunterladen",v -> openUpdateDownload());
        content.addView(updateDownloadButton);
        content.addView(text("Der Download öffnet deinen Browser. Die Installation muss am Tablet bestätigt werden. Nur als Update der bestehenden App installieren; nicht deinstallieren. Android überprüft dabei die App-Signatur.",13));
        ScrollView scroll=new ScrollView(this);
        scroll.addView(content);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("App-Updates").setView(scroll)
            .setPositiveButton("Schließen",null).create();
        dialog.setOnDismissListener(d -> {
            updateDialogStatus=null;updateDownloadButton=null;updateCheckButton=null;
        });
        updateViews();
        dialog.show();
    }

    private void openUpdateDownload() {
        if(!updateAvailable())return;
        try {
            Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse(UpdatePolicy.downloadUrl(latestVersion)));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch(RuntimeException e) {
            Toast.makeText(this,"Kein Browser verfügbar. APK über GitHub Releases am PC laden.",Toast.LENGTH_LONG).show();
        }
    }

    private void maybeCheckUpdate(boolean manual) {
        if(destroyed||!resumed||updateRunning)return;
        long now=SystemClock.elapsedRealtime();
        if(!manual&&!UpdatePolicy.due(prefs.getBoolean(AUTO_UPDATE_CHECK,false),resumed,updateRunning,lastUpdateAttempt,now))return;
        // A manual retry is intentionally user initiated; never overlap network requests.
        lastUpdateAttempt=now;
        updateRunning=true;
        updateStatus="checking";
        latestVersion=null;
        updateViews();
        new Thread(()->{
            String version=null;
            boolean failed=false;
            try {version=GitHubUpdates.check();}catch(Exception e){failed=true;}
            final String result=version;
            final boolean error=failed;
            runOnUiThread(()->{
                if(destroyed)return;
                updateRunning=false;
                lastUpdateCheck=System.currentTimeMillis();
                latestVersion=result;
                updateStatus=error?"error":result==null?"noRelease":
                    UpdatePolicy.compare(result,VERSION)>0?"available":"current";
                updateViews();
                notifyAvailableUpdate();
            });
        },"tablet-manager-update-check").start();
    }

    private static InetAddress privateWifiAddress(ConnectivityManager cm,Network network){
        if(network==null)return null;
        NetworkCapabilities caps=cm.getNetworkCapabilities(network);
        if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            ||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))return null;
        LinkProperties props=cm.getLinkProperties(network);
        if(props==null)return null;
        for(LinkAddress address:props.getLinkAddresses()){
            InetAddress ip=address.getAddress();
            if(ip instanceof Inet4Address&&ip.isSiteLocalAddress())return ip;
        }
        return null;
    }
    private Network selectWifi(ConnectivityManager cm){
        Network active=cm.getActiveNetwork();
        java.util.List<Network> eligible=new java.util.ArrayList<>();
        // Preserve the established Wi-Fi when Android temporarily switches its default route.
        if(privateWifiAddress(cm,selectedWifi)!=null)eligible.add(selectedWifi);
        if(privateWifiAddress(cm,active)!=null&&!eligible.contains(active))eligible.add(active);
        // API 25 compatible fallback: an actual connected private Wi-Fi, never a mobile/VPN address.
        if(eligible.isEmpty())for(Network n:cm.getAllNetworks())
            if(privateWifiAddress(cm,n)!=null&&!eligible.contains(n))eligible.add(n);
        selectedWifi=WifiSelectionPolicy.choose(eligible,selectedWifi,active);
        String route=selectedWifi==null?"none":selectedWifi.equals(active)?"default":"non-default Wi-Fi";
        if(!route.equals(wifiSelection)){
            wifiSelection=route;ClientDiagnostics.record("Wi-Fi selection "+route);
        }
        return selectedWifi;
    }
    private InetAddress wifiAddress() {
        try{
            ConnectivityManager cm=(ConnectivityManager)getSystemService(Context.CONNECTIVITY_SERVICE);
            return cm==null?null:privateWifiAddress(cm,selectWifi(cm));
        }catch(RuntimeException e){return null;}
    }

    private boolean screenInteractive(){
        PowerManager p=(PowerManager)getSystemService(POWER_SERVICE);
        return p==null||p.isInteractive();
    }

    private boolean apiAvailable(){
        android.app.KeyguardManager k=(android.app.KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        return resumed||AutoSleepPolicy.canUseSleepingApi(autoSleepArmed,WakeTestService.automaticFor(this),
            screenInteractive(),k==null||k.isDeviceSecure());
    }

    private void checkRestProbe(LocalApiServer listener,long now) {
        if(listener.busy()||!restRecovery.beginProbe(now))return;
        final int generation=apiGeneration;
        new Thread(()->{
            boolean ok=listener.probe();
            runOnUiThread(()->{
                if(destroyed||generation!=apiGeneration||api!=listener)return;
                String before=restRecovery.probeState();
                restRecovery.finishProbe(ok);
                if(!before.equals(restRecovery.probeState()))
                    ClientDiagnostics.record("REST local HTTP probe "+restRecovery.probeState());
            });
        },"tablet-manager-rest-probe").start();
    }

    private void startApi() {
        if (!apiAvailable()||!prefs.getBoolean("apiEnabled",false)) return;
        InetAddress address = wifiAddress();
        final Network network=selectedWifi;
        long now=SystemClock.elapsedRealtime();
        if (api != null && address != null && address.equals(boundAddress)
            && java.util.Objects.equals(network,boundNetwork) && api.healthy()) {
            if(restRecovery.failed()){
                ClientDiagnostics.record("REST watchdog rebind after failed local HTTP probes");
            }else if(!api.busy()&&restRecovery.idleRebindDue(now)){
                restRecovery.idleRebindStarted();
                ClientDiagnostics.record("REST watchdog rebind after missing authenticated status requests");
            }else{
                checkRestProbe(api,now);
                return;
            }
        }
        if (apiStarting && address != null && address.equals(startingAddress)
            && java.util.Objects.equals(network,startingNetwork)
            && DiagnosticPolicy.setupFresh(apiStartedAt,now)) return;
        if(api!=null&&!api.healthy())ClientDiagnostics.record("REST watchdog restarting unhealthy listener");
        if(api!=null&&address!=null&&(!address.equals(boundAddress)||!java.util.Objects.equals(network,boundNetwork)))
            ClientDiagnostics.record("REST watchdog rebinding changed Wi-Fi address or network");
        if(apiStarting)ClientDiagnostics.record("REST watchdog replacing incomplete setup");
        if(api!=null||apiStarting)stopApi(true);
        if (address == null) {
            apiHealth("waiting for private Wi-Fi");
            statusLabel.setText("REST-Steuerung aus: privates WLAN nicht verfügbar");
            return;
        }
        apiStarting=true;
        apiStartedAt=SystemClock.elapsedRealtime();
        startingAddress=address;
        startingNetwork=network;
        if(!"bind failed".equals(apiHealth))apiHealth("starting");
        final int generation = ++apiGeneration;
        final String secret = token;
        statusLabel.setText("REST-Steuerung wird gestartet …");
        new Thread(() -> {
            try {
                LocalApiServer listener = new LocalApiServer(address, API_PORT, secret, new LocalApiServer.Handler() {
                    private void checkActive() {
                        if (!apiAvailable() || !prefs.getBoolean("apiEnabled",false) || generation != apiGeneration)
                            throw new IllegalStateException("API stopped");
                    }
                    @Override public String status() throws Exception {
                        try{return onUi(() -> {
                            checkActive();
                            String result=deviceStatus();
                            restRecovery.authenticatedStatus(SystemClock.elapsedRealtime());
                            return result;
                        });}
                        catch(Exception e){ClientDiagnostics.exception("REST status failed",e);throw e;}
                    }
                    @Override public String diagnostics() throws Exception {
                        return onUi(() -> {
                            // Existing private-WLAN listener and generation guard applies even
                            // during an owned, armed display-off cycle. No other background access.
                            checkActive();
                            if(!DiagnosticPolicy.canReadRemotely(apiAvailable(),
                                prefs.getBoolean(DiagnosticPolicy.REMOTE_ALLOWED,false))||settingsOpen)
                                throw new LocalApiServer.Forbidden();
                            JSONObject result=new JSONObject();
                            result.put("apiVersion",1);
                            result.put("history",ClientDiagnostics.history());
                            return result.toString();
                        });
                    }
                    @Override public String command(String data) throws Exception {
                        try{return onUi(() -> { checkActive(); return execute(data); });}
                        catch(Exception e){ClientDiagnostics.exception("REST command failed",e);throw e;}
                    }
                });
                runOnUiThread(() -> {
                    if (!apiAvailable() || !prefs.getBoolean("apiEnabled",false) || generation != apiGeneration){
                        listener.close();
                        if(generation==apiGeneration){
                            apiStarting=false;apiStartedAt=-1;startingAddress=null;startingNetwork=null;
                            apiHealth("setup cancelled");
                        }
                    }else {
                        apiStarting=false;
                        apiStartedAt=-1;
                        startingAddress=null;
                        startingNetwork=null;
                        api = listener;
                        boundAddress = address;
                        boundNetwork = network;
                        restRecovery.bound(SystemClock.elapsedRealtime());
                        apiHealth("listening");
                        statusLabel.setText("REST-Steuerung aktiv · " + address.getHostAddress() + ":" + API_PORT);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (generation == apiGeneration) {
                        apiStarting=false;
                        apiStartedAt=-1;
                        startingAddress=null;
                        startingNetwork=null;
                        long errorAt=SystemClock.elapsedRealtime();
                        if(lastBindErrorAt<0||errorAt-lastBindErrorAt>=60000L){
                            lastBindErrorAt=errorAt;
                            ClientDiagnostics.exception("REST bind failed",e);
                        }
                        apiHealth("bind failed");
                        statusLabel.setText("REST-Steuerung konnte nicht gestartet werden (Port/WLAN prüfen)");
                    }
                });
            }
        }, "tablet-manager-listener-setup").start();
    }

    private void stopApi() { stopApi(false); }

    private void stopApi(boolean preserveStatus) {
        apiGeneration++;
        restRecovery.closed(preserveStatus);
        apiStarting=false;
        apiStartedAt=-1;
        startingAddress=null;
        startingNetwork=null;
        if (api != null) api.close();
        api = null;
        boundAddress = null;
        boundNetwork = null;
        apiHealth("stopped");
        if (statusLabel != null) statusLabel.setText("Lokale Steuerung aus");
    }

    private CameraMonitor.Snapshot cameraSnapshot(){
        if(WakeTestService.running())return WakeTestService.snapshot();
        return cameraMonitor==null?new CameraMonitor.Snapshot("off"):cameraMonitor.snapshot();
    }

    private long screenTimeout(){
        try{return Settings.System.getInt(getContentResolver(),Settings.System.SCREEN_OFF_TIMEOUT,30000);}
        catch(RuntimeException e){return -1;}
    }
    boolean autoSleepStillRequested(){return !destroyed&&autoSleepRequested&&blanked;}
    boolean autoSleepForeground(){return resumed&&hasWindowFocus();}
    boolean autoSleepReady(){
        if(!autoSleepStillRequested()||!autoSleepForeground())return false;
        autoSleepArmed=true;
        ClientDiagnostics.record("Auto sleep armed");
        autoSleepStatus="Kamera bereit, warte auf Android-Bildschirmtimeout";
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        return true;
    }
    void autoSleepFinished(String reason,boolean failed){
        if(destroyed)return;
        autoSleepRequested=false;
        autoSleepArmed=false;
        autoSleepStatus=reason;
        autoSleepBlocked|=failed;
        ClientDiagnostics.record("Auto sleep ended "+(failed?"failure: ":"")+reason);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyBlankView(false);
        // Give any in-flight authenticated wake command time to send its response.
        // The API request guard already denies access once this off cycle has ended.
        if(!resumed)networkHandler.postDelayed(()->{if(!resumed&&!autoSleepArmed)stopApi();},2000L);
        refreshCamera();
    }
    void autoSleepWakeResult(String reason,boolean woke){
        if(!destroyed){
            autoSleepStatus=reason;
            if(!woke)autoSleepBlocked=true;
        }
    }
    private void startAutoSleep(){
        if(autoSleepBlocked||wakeTestPreparing||WakeTestService.running())return;
        long timeout=screenTimeout();
        if(!AutoSleepPolicy.canStart(prefs.getBoolean(AutoSleepPolicy.ENABLED,false),
                autoSleepForeground()&&!settingsOpen&&!webDisplayDialogOpen,
                prefs.getBoolean("cameraEnabled",false),prefs.getBoolean("localWakeEnabled",false),
                WakeTestService.notificationsAllowed(this)&&checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED,
                WakeTestService.noSecureLock(this),timeout)){
            autoSleepStatus="Schwarzbild – Display-Aus-Voraussetzungen nicht erfüllt";
            return;
        }
        autoSleepRequested=true;
        autoSleepStatus="Kamera wird vorbereitet";
        ClientDiagnostics.record("Auto sleep preparing camera");
        wakeTestPreparing=true;
        CameraMonitor closing=cameraMonitor;
        cameraMonitor=null;
        Runnable launch=()->runOnUiThread(()->{
            wakeTestPreparing=false;
            if(destroyed)return;
            if(!autoSleepStillRequested()||!autoSleepForeground()){
                autoSleepRequested=false;
            }else if(!WakeTestService.launchAutomatic(this,prefs.getInt("cameraSensitivity",50),timeout)){
                autoSleepFinished("Display-Aus-Dienst konnte nicht starten",true);
            }
            refreshCamera();
        });
        if(closing!=null)closing.close(launch);else launch.run();
    }

    private void startWakeTest(){
        if(!resumed||wakeTestPreparing||WakeTestService.running())return;
        if(!prefs.getBoolean("cameraEnabled",false)||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            Toast.makeText(this,"Bitte zuerst die Frontkamera in den Einstellungen aktivieren und speichern.",Toast.LENGTH_LONG).show();
            return;
        }
        if(!WakeTestService.noSecureLock(this)){
            Toast.makeText(this,"Test bei aktiver sicherer Displaysperre nicht verfügbar.",Toast.LENGTH_LONG).show();
            return;
        }
        if(!WakeTestService.notificationsAllowed(this)){
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},BOOT_NOTIFICATION_PERMISSION);
            Toast.makeText(this,"Benachrichtigungen erlauben und den Test erneut starten.",Toast.LENGTH_LONG).show();
            return;
        }
        wakeTestPreparing=true;
        CameraMonitor closing=cameraMonitor;
        cameraMonitor=null;
        Runnable launch=()->runOnUiThread(()->{
            wakeTestPreparing=false;
            if(destroyed)return;
            if(!resumed||!WakeTestService.launch(this,prefs.getInt("cameraSensitivity",50))){
                Toast.makeText(this,"Test konnte nicht gestartet werden.",Toast.LENGTH_LONG).show();
            }else{
                prefs.edit().putString(WakeTestService.RESULT,"Test läuft").apply();
                Toast.makeText(this,"Kamera wird vorbereitet. Bitte auf Bereit-Hinweis warten.",Toast.LENGTH_LONG).show();
            }
            refreshCamera();
        });
        if(closing!=null)closing.close(launch);else launch.run();
    }

    private void refreshCamera() {
        networkHandler.removeCallbacks(resumeCameraAfterTest);
        if(destroyed||wakeTestPreparing)return;
        if(WakeTestService.running()){
            cameraIndicator.setVisibility(resumed?View.VISIBLE:View.GONE);
            if(resumed)networkHandler.postDelayed(resumeCameraAfterTest,500L);
            return;
        }
        if(cameraMonitor==null){
            if(!resumed)return;
            cameraMonitor=new CameraMonitor(eventAt->runOnUiThread(()->onCameraMotion(eventAt)));
        }
        boolean enabled=resumed&&prefs.getBoolean("cameraEnabled",false);
        boolean granted=checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;
        cameraMonitor.configure(enabled&&granted,prefs.getInt("cameraSensitivity",50));
        cameraIndicator.setVisibility(enabled&&granted?View.VISIBLE:View.GONE);
    }

    private void maybeRequestBootNotification() {
        if(!requestBootNotification||Build.VERSION.SDK_INT<33)return;
        requestBootNotification=false;
        if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},BOOT_NOTIFICATION_PERMISSION);
    }

    private static String recoveryStatusText(String status) {
        switch(status) {
            case "off":return "Aus";
            case "idle":return "Keine passende VIS-Ansicht";
            case "checking":return "Warte auf erste Prüfung";
            case "waitingWifi":return "Warte auf WLAN";
            case "serverUnavailable":return "Webserver nicht erreichbar";
            case "blocked":return "Prüfung blockiert (z. B. Anmeldung, Weiterleitung oder Zertifikat)";
            case "waitingRetry":return "Warte auf nächsten Neuladeversuch";
            case "reloading":return "VIS wird neu geladen";
            case "reachable":return "Webserver erreichbar";
            default:return status;
        }
    }

    private void resetVisRecovery(String current) {
        visRecovery.reset(prefs.getBoolean(VisRecoveryPolicy.ENABLED,false),
            prefs.getString("startUrl",""),current);
        recoveryNetwork=null;
        nextRecoveryProbeAt=0;
    }

    private void reloadDashboard() {
        String current=web.getUrl();
        String target=current;
        // During a known outage, retain the exact VIS route instead of reloading
        // an internal Android error document. An explicit reload resets the old probe.
        if(visRecovery.active()&&visRecovery.pending()) {
            visRecovery.observeCurrent(current);
            if(visRecovery.active())target=visRecovery.target();
        }
        resetVisRecovery(isWebUrl(target)?target:null);
        if(isWebUrl(target)&&!target.equals(current))web.loadUrl(target);
        else web.reload();
    }

    private Network activeWifiNetwork() {
        try {
            ConnectivityManager cm=(ConnectivityManager)getSystemService(Context.CONNECTIVITY_SERVICE);
            return cm==null?null:selectWifi(cm);
        }catch(RuntimeException e){return null;}
    }

    private void checkVisRecovery() {
        if(!resumed||destroyed||!screenInteractive()||!visRecovery.active()||pendingBootUrl!=null||settingsOpen||webDisplayDialogOpen)return;
        // Don't read the previous document's URL while a main-frame navigation is in flight.
        // Hash navigation may not produce onPageStarted; otherwise read the actual latest URL.
        long now=SystemClock.elapsedRealtime();
        if(now>=recoveryLoadingUntil)visRecovery.observeCurrent(web.getUrl());
        if(!visRecovery.active())return;
        Network network=activeWifiNetwork();
        if(network==null) {
            if(recoveryNetwork!=null)visRecovery.invalidateProbe();
            recoveryNetwork=null;
            nextRecoveryProbeAt=0;
            visRecovery.wifiLost();
            return;
        }
        if(!network.equals(recoveryNetwork)) {
            if(recoveryNetwork!=null) {
                visRecovery.invalidateProbe();
                visRecovery.wifiLost();
            }
            recoveryNetwork=network;
            nextRecoveryProbeAt=0;
        }
        if(recoveryProbeRunning||now<nextRecoveryProbeAt||now<recoveryLoadingUntil)return;
        final int generation=visRecovery.generation();
        final String endpoint=visRecovery.endpoint();
        nextRecoveryProbeAt=now+VisRecoveryPolicy.PROBE_INTERVAL_MS;
        recoveryProbeRunning=true;
        new Thread(()->{
            VisRecoveryPolicy.Result result=VisHealthProbe.check(endpoint,
                url->(HttpURLConnection)network.openConnection(url));
            runOnUiThread(()->{
                recoveryProbeRunning=false;
                if(destroyed||!resumed||!screenInteractive()||settingsOpen||webDisplayDialogOpen||
                    generation!=visRecovery.generation()||!network.equals(activeWifiNetwork())||
                    SystemClock.elapsedRealtime()<recoveryLoadingUntil)return;
                visRecovery.observeCurrent(web.getUrl());
                if(generation!=visRecovery.generation())return;
                if(visRecovery.checked(result,SystemClock.elapsedRealtime(),System.currentTimeMillis())) {
                    String target=visRecovery.target();
                    if(target==null)return;
                    ClientDiagnostics.record("VIS recovery reload requested");
                    // If the current document is still displayed, force a real reload rather
                    // than a hash-only navigation. If Android shows an error page, reopen target.
                    recoveryLoadingUntil=SystemClock.elapsedRealtime()+15000L;
                    if(target.equals(web.getUrl()))web.reload();
                    else web.loadUrl(target);
                }
            });
        },"tablet-manager-vis-health").start();
    }

    private void retryConnectivity() {
        if(!resumed||prefs==null)return;
        if(pendingBootUrl!=null&&wifiAddress()!=null) {
            String address=pendingBootUrl;
            pendingBootUrl=null;
            if(isWebUrl(address)){resetVisRecovery(address);web.loadUrl(address);}
        }
        if(prefs.getBoolean("apiEnabled",false))startApi();
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==CAMERA_PERMISSION) {
            if(results.length==0||results[0]!=PackageManager.PERMISSION_GRANTED)
                Toast.makeText(this,"Keine Kamera-Freigabe – Kamera-Automatik pausiert",Toast.LENGTH_LONG).show();
            refreshCamera();
            maybeRequestBootNotification();
        } else if(code==BOOT_NOTIFICATION_PERMISSION&&(results.length==0||results[0]!=PackageManager.PERMISSION_GRANTED)) {
            Toast.makeText(this,"Start-Hinweis und Display-Aus benötigen Benachrichtigungen. In Android-Einstellungen freigeben, falls gewünscht.",Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        ClientDiagnostics.record("Activity resumed");
        resumed = true;
        web.onResume();
        // The camera service may already have cleared autoSleepArmed before onResume.
        // Consume the recorded physical screen-off cycle rather than testing that flag now.
        if(SystemClock.elapsedRealtime()>=recoveryLoadingUntil)visRecovery.observeCurrent(web.getUrl());
        long wakeSleepDuration=visRecovery.physicalWake(SystemClock.elapsedRealtime());
        if(wakeSleepDuration>=0){
            nextRecoveryProbeAt=0;
            ClientDiagnostics.record("VIS wake recovery scheduled; screenOffSec="+(wakeSleepDuration/1000L));
        }
        ensureScreenAwake();
        if(autoSleepArmed&&screenInteractive())WakeTestService.endAutomatic(this,false);
        applyWindowBrightness();
        refreshCamera();
        BootReceiver.cancelNotification(this);
        networkHandler.removeCallbacks(networkWatch);
        retryConnectivity();
        checkVisRecovery();
        maybeCheckUpdate(false);
        notifyAvailableUpdate();
        networkHandler.postDelayed(networkWatch,5000L);
    }

    @Override protected void onPause() {
        super.onPause();
        ClientDiagnostics.record("Activity paused; armed="+autoSleepArmed+" interactive="+screenInteractive());
        resumed = false;
        rememberPhysicalVisSleep();
        web.onPause();
        visRecovery.invalidateProbe();
        networkHandler.removeCallbacks(networkWatch);
        if(!autoSleepArmed){
            if(!screenInteractive())ClientDiagnostics.record("Unarmed screen off; honoring Android pause");
            if(autoSleepRequested){
                autoSleepRequested=false;
                WakeTestService.endAutomatic(this,false);
            }
            refreshCamera();
            stopApi();
        }else networkHandler.postDelayed(networkWatch,5000L);
        // During our own armed display-off cycle the authenticated API is kept bound.
        // Its request guard denies access when another app is foreground and the display is on.
        // The camera service ends the cycle when the user leaves the app.
    }
    private void rememberPhysicalVisSleep(){
        if(autoSleepArmed&&!screenInteractive()){
            long now=SystemClock.elapsedRealtime();
            if(now>=recoveryLoadingUntil)visRecovery.observeCurrent(web.getUrl());
            visRecovery.physicalSleepStarted(now);
        }
    }

    @Override protected void onStop(){
        super.onStop();
        // Some devices switch to non-interactive only after onPause.
        rememberPhysicalVisSleep();
        ClientDiagnostics.record("Activity stopped");
    }
    @Override protected void onUserLeaveHint(){
        super.onUserLeaveHint();
        ClientDiagnostics.record("User leave hint");
        if(autoSleepRequested){
            autoSleepRequested=false;
            WakeTestService.endAutomatic(this,false);
            autoSleepFinished("App verlassen",false);
        }
    }

    @Override protected void onDestroy() {
        destroyed=true;
        ClientDiagnostics.record("Activity destroyed; finishing="+isFinishing());
        WakeTestService.endAutomatic(this,false);
        networkHandler.removeCallbacks(resumeCameraAfterTest);
        visRecovery.invalidateProbe();
        networkHandler.removeCallbacks(networkWatch);
        if(cameraMonitor!=null)cameraMonitor.close();
        stopApi();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private <T> T onUi(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        runOnUiThread(task);
        try { return task.get(3, TimeUnit.SECONDS); }
        catch (TimeoutException e) { task.cancel(false); ClientDiagnostics.record("REST main-thread timeout"); throw e; }
        catch (ExecutionException e) {
            if (e.getCause() instanceof Exception) throw (Exception)e.getCause();
            throw e;
        }
    }

    private void setFullscreen(boolean enable) {
        fullscreen = enable;
        applyChrome();
    }
    private void applyChrome() {
        boolean hide = fullscreen || blanked;
        toolbar.setVisibility(hide ? View.GONE : View.VISIBLE);
        if (hide) {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        } else getWindow().getDecorView().setSystemUiVisibility(0);
        root.requestApplyInsets();
    }
    private void applyWindowBrightness() {
        WindowManager.LayoutParams attrs = getWindow().getAttributes();
        // Android's 0.0 override requests the hardware's minimum brightness.
        // This is a foreground window override, not a system brightness or power change.
        attrs.screenBrightness = BrightnessPolicy.windowBrightness(brightness, blanked);
        getWindow().setAttributes(attrs);
    }
    private void applyBrightness(int value) {
        brightness = BrightnessPolicy.clampVisible(value);
        applyWindowBrightness();
        // Preserve the intended visible brightness even if an automation changes it while blanked.
        if (prefs.getInt("brightness", -1) != brightness) {
            prefs.edit().putInt("brightness", brightness).apply();
        }
    }
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && prefs != null && blank != null) {
            applyWindowBrightness();
        }
    }
    private void onCameraMotion(long eventAt) {
        if(cameraMonitor==null||!cameraMonitor.snapshot().active())return;
        if(LocalWakePolicy.shouldWake(prefs.getBoolean("localWakeEnabled",false),resumed,blanked,
                blankedAt,eventAt,SystemClock.elapsedRealtime())) setBlank(false);
    }
    private void setBlank(boolean value) {
        boolean entering=value&&!blanked;
        if(!value){
            autoSleepRequested=false;
            autoSleepArmed=false;
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            WakeTestService.endAutomatic(this,!screenInteractive());
        }
        applyBlankView(value);
        if(entering&&prefs.getBoolean(AutoSleepPolicy.ENABLED,false))startAutoSleep();
    }
    private void applyBlankView(boolean value) {
        if(value&&!blanked)blankedAt=SystemClock.elapsedRealtime();
        else if(!value)blankedAt=-1;
        blanked = value;
        ensureScreenAwake();
        // Keep the touchable black view and wake mechanisms active; dim only this app window.
        if (value) blank.setVisibility(View.VISIBLE);
        applyWindowBrightness();
        if (!value) blank.setVisibility(View.GONE);
        applyChrome();
    }
    @Override public void onBackPressed() {
        if (blanked) setBlank(false);
        else if (fullscreen) setFullscreen(false);
        else if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    private String deviceStatus() throws JSONException {
        JSONObject data = new JSONObject();
        data.put("apiVersion", 1);
        data.put("model", Build.MODEL);
        data.put("appVersion", VERSION);
        data.put("androidVersion", Build.VERSION.RELEASE);
        data.put("diagnosticsRemoteAllowed",prefs.getBoolean(DiagnosticPolicy.REMOTE_ALLOWED,false));
        data.put("remoteSettingsAllowed",prefs.getBoolean(RemoteSettingsPolicy.ALLOWED,false));
        data.put("startUrl",prefs.getString("startUrl",""));
        data.put("cameraSensitivity",Math.max(1,Math.min(100,prefs.getInt("cameraSensitivity",50))));
        data.put("webZoomEnabled",webDisplay.zoom);
        data.put("webOverview",webDisplay.overview);
        data.put("webWideViewport",webDisplay.wide);
        data.put("webInitialScale",webDisplay.initialScale);
        data.put("webTextZoom",webDisplay.textZoom);
        data.put("webDesktopMode",webDisplay.desktop);
        data.put("webResetZoom",webDisplay.reset);
        data.put("webPositionLock",webDisplay.lock);
        data.put("visRecoveryEnabled",visRecovery.enabled());
        data.put("visRecoveryStatus",visRecovery.status());
        data.put("visRecoveryPending",visRecovery.pending());
        data.put("visRecoveryLastReload",visRecovery.lastReload());
        data.put("updateAutoCheck",prefs.getBoolean(AUTO_UPDATE_CHECK,false));
        data.put("updateCheckStatus",updateStatus);
        data.put("latestAppVersion",latestVersion==null?"":latestVersion);
        data.put("updateAvailable",updateAvailable());
        data.put("lastUpdateCheck",lastUpdateCheck);
        boolean autoStart=prefs.getBoolean(StartupPolicy.AUTO_START,false);
        data.put("autoStartEnabled",autoStart);
        data.put("autoStartMode",StartupPolicy.mode(autoStart,Build.VERSION.SDK_INT,BootReceiver.notificationsAllowed(this)));
        data.put("fullscreenOnStart",prefs.getBoolean(StartupPolicy.FULLSCREEN,false));
        data.put("fullscreen",fullscreen);
        data.put("brightness", brightness);
        data.put("blanked", blanked);
        data.put("physicalSleepEnabled",prefs.getBoolean(AutoSleepPolicy.ENABLED,false));
        data.put("physicalSleepArmed",autoSleepArmed);
        data.put("physicalSleepRemoteAllowed",prefs.getBoolean(RemoteSettingsPolicy.ALLOWED,false)&&prefs.getBoolean(AutoSleepPolicy.REMOTE_ALLOWED,false));
        long androidTimeout=screenTimeout();
        if(androidTimeout>=0)data.put("androidScreenTimeoutSeconds",androidTimeout/1000L);
        data.put("physicalSleepStatus",autoSleepStatus);
        CameraMonitor.Snapshot camera = cameraSnapshot();
        boolean allowed = prefs.getBoolean("cameraEnabled",false) &&
            checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;
        boolean active = allowed && camera.active();
        data.put("cameraActive",active);
        data.put("cameraStatus",prefs.getBoolean("cameraEnabled",false)&&!allowed?"permissionRequired":camera.status);
        if(active) {
            data.put("cameraBrightness",camera.brightness);
            data.put("cameraMotion",camera.motion);
        }
        PowerManager power = (PowerManager)getSystemService(Context.POWER_SERVICE);
        if (power != null) data.put("screenOn", power.isInteractive());
        String current = web.getUrl();
        if (isWebUrl(current)) data.put("url", current);
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level >= 0 && scale > 0) data.put("batteryLevel", Math.round(100f * level / scale));
            int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
            if (plugged >= 0) data.put("plugged", plugged > 0);
            if (battery.hasExtra(BatteryManager.EXTRA_TEMPERATURE))
                data.put("batteryTemperature", battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        }
        return data.toString();
    }

    private void applyRemoteSettings(Object value) throws LocalApiServer.BadRequest {
        // HTTP handler already authenticated the token and checks activity lifecycle.
        if(!prefs.getBoolean(RemoteSettingsPolicy.ALLOWED,false)||settingsOpen||webDisplayDialogOpen)
            throw new LocalApiServer.BadRequest("Remote settings unavailable");
        if(!(value instanceof JSONObject))throw new LocalApiServer.BadRequest("Invalid settings");
        JSONObject object=(JSONObject)value;
        java.util.Map<String,Object> raw=new java.util.LinkedHashMap<>();
        java.util.Iterator<String> keys=object.keys();
        while(keys.hasNext()) {
            String key=keys.next();
            raw.put(key,object.opt(key));
        }
        java.util.Map<String,Object> patch;
        try {patch=RemoteSettingsPolicy.validate(raw);}
        catch(IllegalArgumentException e){throw new LocalApiServer.BadRequest("Invalid settings");}
        // Validate the entire physical-sleep request before changing any preference.
        // Apply only while visible, with explicit separate local consent.
        if(patch.containsKey(AutoSleepPolicy.ENABLED)&&!AutoSleepPolicy.canChangeRemotely(
                prefs.getBoolean(AutoSleepPolicy.REMOTE_ALLOWED,false),autoSleepForeground(),
                Boolean.TRUE.equals(patch.get(AutoSleepPolicy.ENABLED)),
                prefs.getBoolean("cameraEnabled",false),prefs.getBoolean("localWakeEnabled",false),
                WakeTestService.notificationsAllowed(this)&&checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED,
                WakeTestService.noSecureLock(this),screenTimeout()))
            throw new LocalApiServer.BadRequest("Display-Aus-Fernkonfiguration oder Voraussetzungen fehlen");
        boolean previousSleep=prefs.getBoolean(AutoSleepPolicy.ENABLED,false);
        String previousAddress=prefs.getString("startUrl","");
        boolean previousRecovery=prefs.getBoolean(VisRecoveryPolicy.ENABLED,false);
        int previousSensitivity=prefs.getInt("cameraSensitivity",50);
        WebDisplayPolicy.Settings previous=webDisplay;
        SharedPreferences.Editor editor=prefs.edit();
        for(java.util.Map.Entry<String,Object> entry:patch.entrySet()) {
            String key=RemoteSettingsPolicy.preferenceKey(entry.getKey());
            Object next=entry.getValue();
            if(next instanceof Boolean)editor.putBoolean(key,(Boolean)next);
            else if(next instanceof Integer)editor.putInt(key,(Integer)next);
            else editor.putString(key,(String)next);
        }
        editor.apply();
        if(patch.containsKey(AutoSleepPolicy.ENABLED)&&previousSleep!=prefs.getBoolean(AutoSleepPolicy.ENABLED,false)){
            autoSleepBlocked=false;
            autoSleepStatus="Bereit";
            ClientDiagnostics.record("Remote physical sleep "+(prefs.getBoolean(AutoSleepPolicy.ENABLED,false)?"enabled":"disabled"));
            // Never start sleeping halfway through an API response. A newly enabled
            // preference is used at the next blank transition. Cancel an in-flight
            // cycle on disabling and leave ordinary camera/blank behavior intact.
            if(!prefs.getBoolean(AutoSleepPolicy.ENABLED,false)&&(autoSleepRequested||autoSleepArmed))
                setBlank(false);
        }
        String address=prefs.getString("startUrl","");
        boolean addressChanged=NavigationPolicy.addressChanged(previousAddress,address);
        if(addressChanged) {
            pendingBootUrl=null;
            resetVisRecovery(address);
        } else if(previousRecovery!=prefs.getBoolean(VisRecoveryPolicy.ENABLED,false)) {
            String current=web.getUrl();
            resetVisRecovery(isWebUrl(current)?current:address);
        }
        WebDisplayPolicy.Settings next=readWebDisplay();
        applyWebDisplay(previous,next);
        if(addressChanged)web.loadUrl(address);
        else if(WebDisplayPolicy.requiresReload(previous,next)&&isWebUrl(web.getUrl()))reloadDashboard();
        refreshHomeButton();
        if(previousSensitivity!=prefs.getInt("cameraSensitivity",50))refreshCamera();
        if(!prefs.getBoolean(StartupPolicy.AUTO_START,false))BootReceiver.cancelNotification(this);
        // Startup/fullscreen changes take effect next launch. Never request permissions remotely.
    }

    private String execute(String payload) throws Exception {
        JSONObject command;
        try { command = new JSONObject(payload); }
        catch (JSONException e) { throw new LocalApiServer.BadRequest("Invalid JSON"); }
        String id = command.optString("command", "");
        Object value = command.opt("value");
        if(!resumed&&!AutoSleepPolicy.sleepingCommandAllowed(id))
            throw new LocalApiServer.BadRequest("Command unavailable while display is asleep");
        switch (id) {
            case "settings.apply":
                applyRemoteSettings(value);
                break;
            case "display.blank":
                if (!(value instanceof Boolean)) throw new LocalApiServer.BadRequest("Bad value");
                setBlank((Boolean)value);
                break;
            case "display.brightness":
                if (!(value instanceof Number)) throw new LocalApiServer.BadRequest("Bad value");
                double n = ((Number)value).doubleValue();
                if (n < 1 || n > 100 || n != Math.floor(n)) throw new LocalApiServer.BadRequest("Bad brightness");
                applyBrightness((int)n);
                break;
            case "browser.url":
                if (!(value instanceof String) || !isWebUrl((String)value)) throw new LocalApiServer.BadRequest("Bad URL");
                pendingBootUrl=null;
                resetVisRecovery((String)value);
                web.loadUrl((String)value);
                break;
            case "browser.reload":
                if (!Boolean.TRUE.equals(value)) throw new LocalApiServer.BadRequest("Bad value");
                reloadDashboard();
                break;
            case "commands.speak":
                if (!(value instanceof String) || ((String)value).trim().isEmpty() || ((String)value).length() > 1000)
                    throw new LocalApiServer.BadRequest("Bad speech");
                if (!ttsReady || tts == null || tts.speak((String)value, TextToSpeech.QUEUE_FLUSH, null, "tablet-manager") == TextToSpeech.ERROR)
                    throw new IllegalStateException("TTS unavailable");
                break;
            default:
                throw new LocalApiServer.BadRequest("Unsupported command");
        }
        return "{\"ok\":true}";
    }
}
