package kr.micrelay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * 선택한 마이크(예: USB 무선 마이크 수신기) 소리를
 * 미디어 출력(블루투스 이어폰)으로 실시간 전달하는 서비스.
 * 녹음 파일을 만들지 않고, 인터넷을 쓰지 않으며, 광고가 없다.
 */
public class RelayService extends Service {

    public static final String EXTRA_DEVICE_ID = "device_id";
    public static final String ACTION_STOP = "kr.micrelay.STOP";

    /** 화면에서 바로 바꿀 수 있는 설정값 */
    public static volatile float gain = 2.0f;          // 소리 키우기 배율
    public static volatile boolean windCut = true;     // 저음(바람 소리) 줄이기
    public static volatile boolean running = false;
    /** 화면에서 고른 입력/출력 장치 (-1 = 자동). 실행 중에 바꿔도 바로 반영된다 */
    public static volatile int inDeviceId = -1;
    public static volatile int outDeviceId = -1;

    /** 자동 음소거(노이즈 게이트): 말소리가 기준보다 클 때만 소리를 통과시킨다 */
    public static volatile boolean gateOn = true;
    public static volatile float gateThreshold = 600f;  // 입력 크기 기준 (RMS, 16bit)
    public static volatile int holdMs = 800;            // 조용해진 뒤 열어두는 시간
    public static volatile float inputLevel = 0f;       // 화면 표시용 현재 입력 크기
    public static volatile boolean gateOpen = false;    // 화면 표시용 현재 통과 여부

    private static final int SAMPLE_RATE = 48000;
    private static final String CHANNEL_ID = "relay";

    private Thread worker;
    private PowerManager.WakeLock wakeLock;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startAsForeground();

        if (intent != null && intent.hasExtra(EXTRA_DEVICE_ID)) {
            inDeviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1);
        }
        if (worker == null) {
            running = true;
            worker = new Thread(this::relayLoop, "relay");
            worker.start();
        }
        return START_STICKY;
    }

    private void startAsForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "마이크 전달", NotificationManager.IMPORTANCE_LOW));

        Intent stop = new Intent(this, RelayService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent openPi = PendingIntent.getActivity(this, 2,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("마이크 소리를 이어폰으로 전달 중")
                .setContentText("알림의 '중지'를 누르면 멈춰요")
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "중지", stopPi).build())
                .build();

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(1, n);
        }

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "micrelay:relay");
        wakeLock.acquire(12 * 60 * 60 * 1000L); // 최대 12시간
    }

    private AudioDeviceInfo findDevice(int id, int flag) {
        if (id == -1) return null;
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        for (AudioDeviceInfo d : am.getDevices(flag)) {
            if (d.getId() == id) return d;
        }
        return null;
    }

    private void relayLoop() {
        int inMin = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int outMin = AudioTrack.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);

        AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, inMin * 2);
        } catch (SecurityException e) {
            stopSelf();
            return;
        }

        // 고른 마이크(USB 수신기 등)를 우선 입력으로 지정
        int appliedIn = inDeviceId;
        rec.setPreferredDevice(findDevice(appliedIn, AudioManager.GET_DEVICES_INPUTS));

        // 음악(미디어)으로 재생해야 블루투스 이어폰이 통화 모드로 바뀌지 않는다
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build())
                .setBufferSizeInBytes(outMin * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build();

        // 고른 출력 장치(블루투스 이어폰, 스피커 등)로 지정
        int appliedOut = outDeviceId;
        track.setPreferredDevice(findDevice(appliedOut, AudioManager.GET_DEVICES_OUTPUTS));

        short[] buf = new short[Math.max(inMin / 2, 480)];

        // 약 200Hz 아래(바람 '웅' 소리)를 깎는 간단한 하이패스 필터
        float rc = 1f / (2f * (float) Math.PI * 200f);
        float dt = 1f / SAMPLE_RATE;
        float alpha = rc / (rc + dt);
        float prevIn = 0f, prevOut = 0f;

        // 게이트: 기준을 넘으면 바로 열고, 조용해진 뒤 유지 시간만큼 기다렸다가 부드럽게 닫는다
        long holdUntil = 0;
        float gateGain = 0f;
        final float attackStep = 1f / (SAMPLE_RATE * 0.01f);   // 10ms 만에 열림
        final float releaseStep = 1f / (SAMPLE_RATE * 0.15f);  // 150ms 동안 닫힘

        try {
            rec.startRecording();
            track.play();
            while (running) {
                // 실행 중에 화면에서 입력/출력을 바꾸면 바로 반영
                if (appliedIn != inDeviceId) {
                    appliedIn = inDeviceId;
                    rec.setPreferredDevice(findDevice(appliedIn, AudioManager.GET_DEVICES_INPUTS));
                }
                if (appliedOut != outDeviceId) {
                    appliedOut = outDeviceId;
                    track.setPreferredDevice(findDevice(appliedOut, AudioManager.GET_DEVICES_OUTPUTS));
                }
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) continue;
                float g = gain;
                boolean hp = windCut;

                // 1) 바람 소리 필터
                float[] f = new float[n];
                double sum = 0;
                for (int i = 0; i < n; i++) {
                    float x = buf[i];
                    float y = x;
                    if (hp) {
                        y = alpha * (prevOut + x - prevIn);
                        prevIn = x;
                        prevOut = y;
                    }
                    f[i] = y;
                    sum += (double) y * y;
                }

                // 2) 입력 크기 측정과 게이트 판단
                float rms = (float) Math.sqrt(sum / n);
                inputLevel = rms;
                long now = System.currentTimeMillis();
                boolean gating = gateOn;
                if (!gating || rms >= gateThreshold) holdUntil = now + holdMs;
                boolean open = now < holdUntil;
                gateOpen = open;

                // 3) 게이트 적용 + 소리 키우기
                for (int i = 0; i < n; i++) {
                    if (open) gateGain = Math.min(1f, gateGain + attackStep);
                    else gateGain = Math.max(0f, gateGain - releaseStep);
                    float y = f[i] * gateGain * g;
                    if (y > 32767f) y = 32767f;
                    if (y < -32768f) y = -32768f;
                    buf[i] = (short) y;
                }
                track.write(buf, 0, n);
            }
        } catch (Exception ignored) {
        } finally {
            try { rec.stop(); } catch (Exception ignored) { }
            try { track.stop(); } catch (Exception ignored) { }
            rec.release();
            track.release();
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        if (worker != null) {
            try { worker.join(1000); } catch (InterruptedException ignored) { }
            worker = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
