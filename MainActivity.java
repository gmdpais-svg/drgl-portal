package ng.drgl.portal;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.graphics.Color;
import android.view.Gravity;

import java.util.ArrayList;
import java.util.List;

/** Roy's Portal in a full-screen browser, plus the background track log. */
public class MainActivity extends Activity {
    private static final int RQ_LOC = 11, RQ_NOTIF = 12, RQ_BG = 13, RQ_FILE = 21, RQ_MEDIA = 14;
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private PermissionRequest mediaReq;   // microphone / camera for Messenger calls and voice notes
    private GeolocationPermissions.Callback geoCb; private String geoOrigin;
    private Store st;
    Updater upd;   // the app updates itself from the portal (Apps Script ?raw=apk)
    private View splash;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); requestWindowFeature(Window.FEATURE_NO_TITLE);
        st = new Store(this);
        web = new WebView(this);
        FrameLayout root = new FrameLayout(this); root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        splash = buildSplash(); root.addView(splash, new FrameLayout.LayoutParams(-1, -1)); setContentView(root);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setDatabaseEnabled(true); s.setGeolocationEnabled(true);
        s.setAllowFileAccess(false); s.setMediaPlaybackRequiresUserGesture(false); s.setLoadWithOverviewMode(true); s.setUseWideViewPort(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT); s.setSupportMultipleWindows(false); s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setUserAgentString(s.getUserAgentString() + " DRGLApp/1.0");
        upd = new Updater(this);
        web.addJavascriptInterface(new Bridge(this), "DRGLNative");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl(); String host = u.getHost() == null ? "" : u.getHost();
                if (!"http".equals(u.getScheme()) && !"https".equals(u.getScheme())) { open(u); return true; }
                if (host.endsWith("google.com") && (u.getPath() != null && u.getPath().startsWith("/maps")) || host.startsWith("maps.")) { open(u); return true; }
                return false;   // the portal, Apps Script and Google sign-in stay inside the app
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) { if (!fallback(r.getUrl())) offlinePage(); }
            }
            @SuppressWarnings("deprecation")
            @Override public void onReceivedError(WebView v, int code, String desc, String failingUrl) {   // older Android versions
                if (Build.VERSION.SDK_INT < 23) { if (!fallback(failingUrl == null ? null : Uri.parse(failingUrl))) offlinePage(); }
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, android.webkit.WebResourceResponse res) {
                if (r.isForMainFrame() && res != null && res.getStatusCode() >= 400) fallback(r.getUrl());
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap f) { super.onPageStarted(v, url, f); }
            @Override public void onPageFinished(WebView v, String url) {
                super.onPageFinished(v, url); hideSplash();
                if (url != null && url.startsWith("http")) {
                    Uri u = Uri.parse(url); String h = u.getHost() == null ? "" : u.getHost();
                    if (h.endsWith("github.io") && !pageFailed) { st.put("ghBad", ""); triedAlt = false; }    // the GitHub copy works on this network again
                    if (clearAfterAlt) { clearAfterAlt = false; v.clearHistory(); }                         // Back must not return to the error page
                }
                pageFailed = false;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (hasLoc()) cb.invoke(origin, true, true);
                else { geoCb = cb; geoOrigin = origin; requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, RQ_LOC); }
            }
            /** Messenger calls and voice notes: the portal (GitHub copy or Apps Script) asks for the microphone / camera. */
            @Override public void onPermissionRequest(final PermissionRequest r) {
                runOnUiThread(new Runnable() { public void run() {
                    String h = r.getOrigin() == null || r.getOrigin().getHost() == null ? "" : r.getOrigin().getHost();
                    if (!(h.endsWith("github.io") || h.endsWith("google.com") || h.endsWith("googleusercontent.com"))) { r.deny(); return; }
                    List<String> miss = new ArrayList<>();
                    for (String res : r.getResources()) {
                        String perm = PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res) ? Manifest.permission.RECORD_AUDIO : PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res) ? Manifest.permission.CAMERA : null;
                        if (perm != null && checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED && !miss.contains(perm)) miss.add(perm);
                    }
                    if (miss.isEmpty()) { grantMedia(r); return; }
                    if (mediaReq != null) mediaReq.deny();
                    mediaReq = r; requestPermissions(miss.toArray(new String[0]), RQ_MEDIA);
                } });
            }
            @Override public void onPermissionRequestCanceled(PermissionRequest r) { if (mediaReq == r) mediaReq = null; }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null); fileCb = cb;
                try { startActivityForResult(p.createIntent(), RQ_FILE); } catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        web.postDelayed(new Runnable() { public void run() { hideSplash(); } }, 12000);
        String url = startUrl();
        if (b != null) web.restoreState(b); else web.loadUrl(url);
        if (st.enabled() && hasLoc()) TrackService.start(this);
    }

    /** DRGL splash while the portal loads. */
    private View buildSplash() {
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setGravity(Gravity.CENTER); l.setBackgroundColor(Color.parseColor(getString(R.string.splash_color)));
        ImageView logo = new ImageView(this); logo.setImageResource(R.mipmap.ic_launcher); int sz = (int) (112 * getResources().getDisplayMetrics().density); l.addView(logo, new LinearLayout.LayoutParams(sz, sz));
        TextView t = new TextView(this); t.setText(getString(R.string.app_name)); t.setTextColor(Color.WHITE); t.setTextSize(26); t.setPadding(0, sz / 5, 0, 0); t.setGravity(Gravity.CENTER); l.addView(t);
        TextView s2 = new TextView(this); s2.setText(getString(R.string.splash_sub)); s2.setTextColor(Color.parseColor("#AFC0FF")); s2.setTextSize(14); s2.setGravity(Gravity.CENTER); l.addView(s2);
        ProgressBar pb = new ProgressBar(this); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.topMargin = sz / 3; l.addView(pb, lp);
        return l;
    }
    void hideSplash() { if (splash == null || splash.getVisibility() != View.VISIBLE) return; final View sp = splash; sp.animate().alpha(0f).setDuration(300).withEndAction(new Runnable() { public void run() { sp.setVisibility(View.GONE); } }).start(); }
    /** Status / navigation bar colours to match the portal's top bar (light or dark mode). */
    void setBars(String color, boolean lightBars) {
        try { int c = Color.parseColor(color); Window w = getWindow(); w.setStatusBarColor(c); w.setNavigationBarColor(c);
            if (Build.VERSION.SDK_INT >= 23) { int f = w.getDecorView().getSystemUiVisibility(); f = lightBars ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                if (Build.VERSION.SDK_INT >= 26) f = lightBars ? (f | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR); w.getDecorView().setSystemUiVisibility(f); }
        } catch (Exception ignored) { }
    }

    private void open(Uri u) { try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { } }

    private void offlinePage() {
        web.loadDataWithBaseURL(null, "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='font-family:sans-serif;margin:0;padding:48px 24px;color:#e7eaf3;background:#0d1b4b;text-align:center'><div style='font-size:56px'>📴</div><h2 style='margin:8px 0 6px'>No network</h2><p style='color:#afc0ff;line-height:1.5'>The portal could not be reached. The field track log keeps recording on this phone and is sent when the network returns.</p><p><button style='padding:14px 28px;font-size:16px;border:0;border-radius:14px;background:#3b5bdb;color:#fff;font-weight:700' onclick='location.href=\"" + portal() + "\"'>Try again</button></p><p style='margin-top:40px;color:#afc0ff'><a style='color:#fff' href='#' onclick='DRGLNative.phoneSettings();return false'>Phone settings for tracking</a> · <a style='color:#fff' href='#' onclick='DRGLNative.changeAddress();return false'>Portal address</a></p></body></html>", "text/html", "utf-8", null);
    }
    /** The GitHub copy failed to load (some networks refuse github.io): open the portal straight from Apps Script
     *  instead, and keep using Apps Script on this phone for 3 days before trying GitHub again. */
    private boolean triedAlt = false, clearAfterAlt = false, pageFailed = false;
    private static final long GH_RETRY_MS = 3L * 24 * 3600 * 1000;
    private boolean fallback(Uri failed) {
        pageFailed = true;
        if (triedAlt || failed == null || failed.getHost() == null || !failed.getHost().endsWith("github.io")) return false;
        triedAlt = true; clearAfterAlt = true; st.put("ghBad", String.valueOf(System.currentTimeMillis()));
        final String alt = getString(R.string.portal_url_alt);
        web.post(new Runnable() { public void run() { web.stopLoading(); web.loadUrl(alt); } }); return true;
    }
    private boolean ghBadRecently() { try { String t = st.s("ghBad"); return t.length() > 0 && System.currentTimeMillis() - Long.parseLong(t) < GH_RETRY_MS; } catch (Exception e) { return false; } }
    /** Where to start: a saved custom address, else GitHub — or Apps Script straight away when GitHub failed on this phone lately. */
    private String startUrl() {
        String u = st.s("portalUrl"); if (u.length() > 0) return u;
        if (ghBadRecently()) { triedAlt = true; return getString(R.string.portal_url_alt); }
        return getString(R.string.portal_url);
    }
    private String portal() { String u = st.s("portalUrl"); return u.length() == 0 ? (ghBadRecently() ? getString(R.string.portal_url_alt) : getString(R.string.portal_url)) : u; }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else moveTaskToBack(true); }

    /** Change the portal address (for example to the GitHub Pages copy) — from the offline page or DRGLNative.changeAddress(). */
    void changeAddress() {
        final EditText in = new EditText(this); in.setText(portal());
        new AlertDialog.Builder(this).setTitle("Portal address").setView(in)
            .setPositiveButton("Open", (d, w) -> { st.put("portalUrl", in.getText().toString().trim()); web.loadUrl(portal()); })
            .setNeutralButton("Default", (d, w) -> { st.put("portalUrl", ""); web.loadUrl(portal()); })
            .setNegativeButton("Cancel", null).show();
    }

    // ---------------------------------------------------------------- permissions, step by step
    boolean hasLoc() { return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED; }
    boolean hasBackgroundLocation() { return Build.VERSION.SDK_INT < 29 || checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED; }
    boolean batteryOptimised() { PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE); return Build.VERSION.SDK_INT >= 23 && pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName()); }

    void ensurePermsAndStart() {
        if (!hasLoc()) {
            new AlertDialog.Builder(this).setTitle("📡 Field track log").setCancelable(false)
                .setMessage("Management has switched on the field track log for you. The app records your GPS track during working hours — also with the screen off — and sends it to the office, like a hand-held GPS track log.\n\nPlease allow location on the next screen (choose \"While using the app\" or \"Precise\").")
                .setPositiveButton("Continue", (d, w) -> requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, RQ_LOC)).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !st.p.getBoolean("askedNotif", false)) {
            st.p.edit().putBoolean("askedNotif", true).apply(); requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, RQ_NOTIF); return;
        }
        TrackService.start(this);
        if (batteryOptimised() && !st.p.getBoolean("askedBatt", false)) {
            st.p.edit().putBoolean("askedBatt", true).apply();
            new AlertDialog.Builder(this).setTitle("Keep tracking with the screen off").setMessage("Some phones stop apps in the background to save battery. On the next screen choose \"Allow\" so the track log is not stopped.")
                .setPositiveButton("Continue", (d, w) -> { try { startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))); } catch (Exception e) { askBackground(false); } }).show();
            return;
        }
        askBackground(false);
    }
    /** "Allow all the time" lets the track log restart by itself after the phone is switched off and on. */
    void askBackground(boolean force) {
        if (hasBackgroundLocation() && !force) return;
        if (!force && st.p.getBoolean("askedBg", false)) return;
        st.p.edit().putBoolean("askedBg", true).apply();
        List<String> tips = new ArrayList<>();
        if (!hasBackgroundLocation()) tips.add("• Location → \"Allow all the time\" (so tracking restarts after the phone restarts)");
        if (batteryOptimised()) tips.add("• Battery → \"Unrestricted\" / \"Don't optimise\"");
        tips.add("• On Tecno, Infinix, itel, Xiaomi and Huawei phones also turn on \"Auto-start\" for Roy's Portal");
        StringBuilder m = new StringBuilder("For tracking with the screen off, set these for Roy's Portal in the phone settings:\n\n"); for (String t : tips) m.append(t).append('\n');
        new AlertDialog.Builder(this).setTitle("Phone settings for tracking").setMessage(m.toString())
            .setPositiveButton("Open app settings", (d, w) -> { try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { } })
            .setNegativeButton("Later", null).show();
    }

    @Override public void onRequestPermissionsResult(int rq, String[] perms, int[] res) {
        super.onRequestPermissionsResult(rq, perms, res);
        if (rq == RQ_LOC) {
            boolean ok = hasLoc();
            if (geoCb != null) { geoCb.invoke(geoOrigin, ok, ok); geoCb = null; }
            if (ok && st.enabled()) ensurePermsAndStart();
        } else if (rq == RQ_NOTIF) { if (st.enabled()) ensurePermsAndStart(); }
        else if (rq == RQ_MEDIA && mediaReq != null) { PermissionRequest r = mediaReq; mediaReq = null; grantMedia(r); }
    }
    /** Grant the page only what Android has allowed (microphone and / or camera). */
    private void grantMedia(PermissionRequest r) {
        List<String> ok = new ArrayList<>();
        for (String res : r.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) ok.add(res);
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res) && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) ok.add(res);
        }
        if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
    }
    @Override protected void onActivityResult(int rq, int rc, Intent data) {
        super.onActivityResult(rq, rc, data);
        if (rq == RQ_FILE && fileCb != null) { fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(rc, data)); fileCb = null; }
    }
    @Override protected void onResume() { super.onResume(); web.onResume(); if (upd != null) upd.resume(); if (st.enabled() && hasLoc() && !TrackService.running) TrackService.start(this); }
    @Override protected void onPause() { web.onPause(); super.onPause(); }
    @Override protected void onDestroy() { if (web != null) { web.setVisibility(View.GONE); web.destroy(); } super.onDestroy(); }
}
