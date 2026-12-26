package kr.livetr;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * 번역 중 알림 서비스.
 * 이 알림이 떠 있는 동안에는 앱을 뒤로 넘기거나 화면을 꺼도 마이크로 계속 들을 수 있다.
 * (안드로이드는 알림 없이 뒤에서 마이크를 쓰지 못하게 막음 – 몰래 듣기 방지)
 */
public class MicService extends Service {

    public static final String ACTION_STOP = "kr.livetr.STOP";
    public static volatile Runnable onStopRequested;
    private static final String CH = "translating";
    private PowerManager.WakeLock wake;

    /** 알림 만들기 (폰 소리 모드의 CaptureService도 같이 씀) */
    static Notification build(Service s, Class<?> stopTarget) {
        NotificationManager nm = (NotificationManager) s.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH, I18n.t("실시간 번역 중"), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(s, 0,
                new Intent(s, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(s, 1,
                new Intent(s, stopTarget).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(s, CH)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(I18n.t("실시간 번역 중"))
                .setContentText(I18n.t("소리를 듣고 번역하고 있어요. 누르면 앱으로 돌아가요."))
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, I18n.t("■ 멈춤"), stop).build())
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            Runnable r = onStopRequested;
            if (r != null) r.run();
            stopSelf();
            return START_NOT_STICKY;
        }
        Notification n = build(this, MicService.class);
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(3, n);
        }
        if (wake == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "livetr:translate");
            wake.acquire(4 * 60 * 60 * 1000L);   // 최대 4시간
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (wake != null && wake.isHeld()) wake.release();
        wake = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
