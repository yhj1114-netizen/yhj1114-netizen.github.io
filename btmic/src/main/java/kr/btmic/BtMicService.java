package kr.btmic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * 폰 전체의 통화/녹음 경로를 블루투스 이어폰 마이크로 고정해 두는 서비스.
 * 이 앱은 직접 녹음하지 않는다. 블루투스 통화 연결(SCO / LE 통화)을 열어 두기만 하면
 * 구글 번역 같은 다른 앱의 마이크 입력도 이어폰 쪽으로 가는 경우가 많다.
 * (안드로이드 버전/제조사에 따라 다를 수 있다)
 */
public class BtMicService extends Service {

    public static final String ACTION_STOP = "kr.btmic.STOP";
    private static final String CHANNEL_ID = "btmic";

    public static volatile boolean running = false;
    public static volatile boolean useCallMode = true;
    public static volatile String status = "꺼져 있어요";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioManager am;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startAsForeground();
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (!running) {
            running = true;
            handler.post(keeper);
        }
        return START_STICKY;
    }

    /** 2초마다 확인해서, 다른 앱이 경로를 바꿔 놓으면 다시 이어폰으로 돌려놓는다 */
    private final Runnable keeper = new Runnable() {
        public void run() {
            if (!running) return;
            apply();
            handler.postDelayed(this, 2000);
        }
    };

    private void apply() {
        if (useCallMode && am.getMode() != AudioManager.MODE_IN_COMMUNICATION
                && am.getMode() != AudioManager.MODE_IN_CALL) {
            try { am.setMode(AudioManager.MODE_IN_COMMUNICATION); } catch (Exception ignored) { }
        }

        if (Build.VERSION.SDK_INT >= 31) {
            AudioDeviceInfo cur = am.getCommunicationDevice();
            if (isBt(cur)) {
                status = "켜짐 – 이어폰 마이크 사용 중 (" + cur.getProductName() + ")";
                return;
            }
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                if (isBt(d) && am.setCommunicationDevice(d)) {
                    status = "켜짐 – 이어폰 마이크 사용 중 (" + d.getProductName() + ")";
                    return;
                }
            }
        }
        // 예전 방식
        try {
            if (!am.isBluetoothScoOn()) {
                am.startBluetoothSco();
                am.setBluetoothScoOn(true);
            }
        } catch (Exception ignored) { }
        status = am.isBluetoothScoOn()
                ? "켜짐 – 이어폰 마이크 사용 중"
                : "연결 대기 중 – 블루투스 이어폰이 연결돼 있고 '통화'가 켜져 있는지 확인하세요";
    }

    private static boolean isBt(AudioDeviceInfo d) {
        if (d == null) return false;
        int t = d.getType();
        return t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET);
    }

    private void release() {
        if (am == null) return;
        try { if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice(); } catch (Exception ignored) { }
        try { am.setBluetoothScoOn(false); am.stopBluetoothSco(); } catch (Exception ignored) { }
        try { am.setMode(AudioManager.MODE_NORMAL); } catch (Exception ignored) { }
    }

    private void startAsForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "블루투스 마이크 고정", NotificationManager.IMPORTANCE_LOW));

        PendingIntent stopPi = PendingIntent.getService(this, 1,
                new Intent(this, BtMicService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent openPi = PendingIntent.getActivity(this, 2,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("블루투스 이어폰 마이크 고정 중")
                .setContentText("다른 앱의 마이크 입력을 이어폰으로 보내요. '끄기'로 멈춰요")
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "끄기", stopPi).build())
                .build();

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(1, n);
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(keeper);
        release();
        status = "꺼져 있어요";
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
