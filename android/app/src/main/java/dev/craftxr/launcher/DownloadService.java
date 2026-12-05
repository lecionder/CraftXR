package dev.craftxr.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

import dev.craftxr.core.Log;
import dev.craftxr.core.download.DownloadBatch;

/**
 * Keeps the launcher process alive (dataSync foreground service) while a download batch runs,
 * so installing ~700 MB of game files survives the panel being closed or backgrounded.
 */
public final class DownloadService extends Service implements Downloads.Observer {
    private static final String CHANNEL = "downloads";
    private static final int ID = 42;
    private NotificationManager nm;
    private long lastUpdate;

    static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, DownloadService.class));
        } catch (RuntimeException e) {
            // Background-start restrictions: downloads still run while the panel is open.
            Log.w("DownloadService", "Foreground service not started", e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(ID, build(getString(R.string.downloads), "", 0, true), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        Downloads d = CraftXRApp.get().downloads();
        d.addObserver(this);
        if (!d.isBusy()) stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public void onDownloadUpdate(DownloadBatch batch, DownloadBatch.Snapshot s, boolean finished) {
        if (batch == null || s == null || s.isFinished()) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastUpdate < 1000) return;
        lastUpdate = now;
        nm.notify(ID, build(batch.name, s.filesDone + "/" + s.filesTotal + " files · " + Format.bytes(s.doneBytes),
                (int) (s.fraction() * 100), false));
    }

    private Notification build(String title, String text, int pct, boolean indeterminate) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, DownloadsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setProgress(100, pct, indeterminate)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build();
    }

    @Override
    public void onDestroy() {
        CraftXRApp.get().downloads().removeObserver(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
