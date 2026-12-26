package kr.livetr;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;

/**
 * 폰에서 재생되는 소리(유튜브 등)를 받기 위한 권한(MediaProjection)을 들고 있는 서비스.
 * 안드로이드 14부터는 이 권한을 쓰려면 이런 '알림이 떠 있는 서비스'가 꼭 필요하다.
 */
public class CaptureService extends Service {

    public static volatile MediaProjection projection;
    public static volatile Runnable onReady;
    public static volatile Runnable onFail;

    private static final String CH = "capture";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && MicService.ACTION_STOP.equals(intent.getAction())) {
            Runnable r = MicService.onStopRequested;
            if (r != null) r.run();
            stopSelf();
            return START_NOT_STICKY;
        }
        Notification n = MicService.build(this, CaptureService.class);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(2, n);
        }

        try {
            int code = intent.getIntExtra("code", 0);
            Intent data = intent.getParcelableExtra("data");
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(code, data);
            if (Build.VERSION.SDK_INT >= 34) {
                projection.registerCallback(new MediaProjection.Callback() {
                    @Override public void onStop() { projection = null; }
                }, null);
            }
            Runnable r = onReady;
            if (r != null) r.run();
        } catch (Exception e) {
            projection = null;
            Runnable r = onFail;
            if (r != null) r.run();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        MediaProjection p = projection;
        projection = null;
        if (p != null) try { p.stop(); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
