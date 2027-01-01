package ng.drgl.portal;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/** The app updates itself: it asks the portal's Apps Script (?raw=apk) whether a newer Roy's Portal APK is on the GMD's
 *  Google Drive, downloads it and opens the Android installer (one tap: "Update"). No more sending APK files to staff. */
final class Updater {
    private static final long EVERY = 6L * 3600 * 1000;
    private final MainActivity act; private final Store st;
    private long dlId = -1; private Uri pending = null; private boolean asking = false;
    Updater(MainActivity a) { act = a; st = new Store(a); }

    private int myCode() { try { return act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; } }
    String myName() { try { return act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }

    /** Called on start and on resume (every 6 h), or by the portal ("Check for app update"). */
    void check(final boolean manual) {
        if (pending != null) { install(pending); return; }
        if (!manual) { long last = 0; try { last = Long.parseLong(st.s("updChecked")); } catch (Exception e) { } if (System.currentTimeMillis() - last < EVERY) return; }
        st.put("updChecked", String.valueOf(System.currentTimeMillis()));
        new Thread(new Runnable() { public void run() {
            try {
                String base = act.getString(R.string.portal_url_alt);
                JSONObject j = new JSONObject(get(base + (base.contains("?") ? "&" : "?") + "raw=apk"));
                final int code = j.optInt("code", 0); final String name = j.optString("name", ""), url = j.optString("url", ""), notes = j.optString("notes", "");
                final boolean force = j.optBoolean("force", false);
                act.runOnUiThread(new Runnable() { public void run() {
                    if (code > myCode() && url.length() > 0) offer(code, name, url, notes, force);
                    else if (manual) Toast.makeText(act, act.getString(R.string.app_name) + " is up to date (" + myName() + ")", Toast.LENGTH_LONG).show();
                } });
            } catch (final Exception e) {
                if (manual) act.runOnUiThread(new Runnable() { public void run() { Toast.makeText(act, "Could not check for updates: " + e.getMessage(), Toast.LENGTH_LONG).show(); } });
            }
        } }).start();
    }
    private String get(String u) throws Exception {
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection(); c.setInstanceFollowRedirects(false); c.setConnectTimeout(20000); c.setReadTimeout(30000);
            int rc = c.getResponseCode();
            if (rc >= 300 && rc < 400) { u = c.getHeaderField("Location"); c.disconnect(); continue; }
            if (rc != 200) throw new Exception("HTTP " + rc);
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8")); StringBuilder b = new StringBuilder(); String l; while ((l = r.readLine()) != null) b.append(l); r.close(); return b.toString();
        }
        throw new Exception("Too many redirects");
    }
    private void offer(int code, String name, final String url, String notes, boolean force) {
        if (asking || act.isFinishing()) return; asking = true;
        AlertDialog.Builder d = new AlertDialog.Builder(act).setTitle("Update available — " + act.getString(R.string.app_name) + " " + name)
            .setMessage((notes.length() > 0 ? notes + "\n\n" : "") + "You have " + myName() + ". Tap Update: the new version downloads and Android asks you to confirm the install. Your sign-in and field track log are kept.")
            .setPositiveButton("Update", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface x, int w) { asking = false; download(url); } })
            .setCancelable(!force);
        if (!force) d.setNegativeButton("Later", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface x, int w) { asking = false; } });
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() { public void onDismiss(android.content.DialogInterface x) { asking = false; } });
        d.show();
    }
    private void download(String url) {
        try {
            File old = new File(act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "RoysPortal-update.apk"); if (old.exists()) old.delete();
            DownloadManager dm = (DownloadManager) act.getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url)).setTitle(act.getString(R.string.app_name) + " update").setDescription("Downloading the new version")
                .setMimeType("application/vnd.android.package-archive").setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(act, Environment.DIRECTORY_DOWNLOADS, "RoysPortal-update.apk");
            BroadcastReceiver rcv = new BroadcastReceiver() { public void onReceive(Context c, Intent i) {
                long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1); if (id != dlId) return;
                try { act.unregisterReceiver(this); } catch (Exception e) { }
                DownloadManager m = (DownloadManager) act.getSystemService(Context.DOWNLOAD_SERVICE); Uri u = m.getUriForDownloadedFile(id);
                if (u == null) { Toast.makeText(act, "The update could not be downloaded — try again later", Toast.LENGTH_LONG).show(); return; }
                install(u);
            } };
            if (Build.VERSION.SDK_INT >= 33) act.registerReceiver(rcv, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED);
            else act.registerReceiver(rcv, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
            dlId = dm.enqueue(r);
            Toast.makeText(act, "Downloading the update…", Toast.LENGTH_SHORT).show();
        } catch (Exception e) { Toast.makeText(act, "Update failed: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }
    /** Open the Android installer. The first time, Android asks to allow "Install unknown apps" for Roy's Portal. */
    private void install(Uri u) {
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            pending = u;
            new AlertDialog.Builder(act).setTitle("One-time permission").setMessage("To update itself, " + act.getString(R.string.app_name) + " needs \"Allow from this source\" (install unknown apps). Turn it on, then come back — the update continues.")
                .setPositiveButton("Open settings", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface x, int w) {
                    try { act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.getPackageName()))); } catch (Exception e) { } } })
                .setNegativeButton("Later", null).show();
            return;
        }
        pending = null;
        try { Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK); act.startActivity(i); }
        catch (Exception e) { Toast.makeText(act, "Could not open the installer: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
    }
    /** Back from the "install unknown apps" setting: carry on with a downloaded update. */
    void resume() { if (pending != null && (Build.VERSION.SDK_INT < 26 || act.getPackageManager().canRequestPackageInstalls())) install(pending); else check(false); }
}
