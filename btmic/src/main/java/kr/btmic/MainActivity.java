package kr.btmic;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final String TRANSLATE_PKG = "com.google.android.apps.translate";

    private Button toggleBtn, testBtn;
    private TextView statusView, testView;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private volatile boolean testing = false;
    private volatile String testText = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("블루투스 마이크 고정");
        title.setTextSize(24);
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("켜 두면 구글 번역 같은 다른 앱이 폰 마이크 대신 블루투스 이어폰 마이크로 소리를 받도록 해요.\n");
        desc.setTextSize(15);
        root.addView(desc);

        toggleBtn = new Button(this);
        toggleBtn.setTextSize(22);
        toggleBtn.setMinHeight(dp(80));
        toggleBtn.setOnClickListener(v -> toggle());
        root.addView(toggleBtn);

        statusView = new TextView(this);
        statusView.setTextSize(16);
        statusView.setPadding(0, dp(10), 0, dp(10));
        root.addView(statusView);

        CheckBox callMode = new CheckBox(this);
        callMode.setText("통화 모드로 전환 (권장 – 끄면 일부 폰에서 이어폰 마이크가 안 잡힐 수 있어요)");
        callMode.setChecked(BtMicService.useCallMode);
        callMode.setOnCheckedChangeListener((c, on) -> BtMicService.useCallMode = on);
        root.addView(callMode);

        Button openTranslate = new Button(this);
        openTranslate.setText("구글 번역 열기");
        openTranslate.setOnClickListener(v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(TRANSLATE_PKG);
            if (i != null) startActivity(i);
            else Toast.makeText(this, "구글 번역 앱을 찾지 못했어요", Toast.LENGTH_SHORT).show();
        });
        root.addView(openTranslate);

        TextView testTitle = new TextView(this);
        testTitle.setText("\n확인용 마이크 테스트");
        testTitle.setTextSize(18);
        root.addView(testTitle);

        TextView testDesc = new TextView(this);
        testDesc.setText("다른 앱(음성 인식)과 같은 방식으로 잠깐 녹음해서, 소리가 어느 마이크로 들어오는지 보여줘요. "
                + "켜기 → 테스트 시작 → 이어폰에 대고 말해 보세요. 녹음 파일은 만들지 않아요.");
        root.addView(testDesc);

        testBtn = new Button(this);
        testBtn.setText("테스트 시작");
        testBtn.setOnClickListener(v -> toggleTest());
        root.addView(testBtn);

        testView = new TextView(this);
        testView.setTextSize(16);
        root.addView(testView);

        TextView help = new TextView(this);
        help.setText("\n사용 순서\n"
                + "1. 블루투스 이어폰을 폰에 연결해요.\n"
                + "2. 위의 큰 버튼으로 켜요. 상태가 '켜짐'이 되면 준비 완료.\n"
                + "3. '구글 번역 열기'를 눌러 마이크 버튼으로 말해요.\n"
                + "4. 다 쓰면 끄기를 눌러요. (켜 두는 동안은 음악이 통화 음질로 들릴 수 있어요)\n\n"
                + "안 될 때\n"
                + "• 폰 설정 → 블루투스 → 이어폰 옆 톱니바퀴 → '통화'가 켜져 있는지 확인\n"
                + "• 구글 번역을 완전히 닫았다가 다시 열기\n"
                + "• 폰 기종/안드로이드 버전에 따라 다른 앱의 마이크까지는 바뀌지 않을 수 있어요. "
                + "테스트에서 '블루투스'로 나오는데도 번역기에서 안 되면 그런 경우예요.");
        help.setTextSize(14);
        root.addView(help);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        askPermissions();
    }

    private void toggle() {
        if (BtMicService.running) {
            startService(new Intent(this, BtMicService.class).setAction(BtMicService.ACTION_STOP));
        } else {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                askPermissions();
                return;
            }
            startForegroundService(new Intent(this, BtMicService.class));
        }
    }

    private void toggleTest() {
        if (testing) { testing = false; return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askPermissions();
            return;
        }
        testing = true;
        new Thread(this::testLoop, "mictest").start();
    }

    private void testLoop() {
        int sr = 16000;
        int min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sr,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2);
            rec.startRecording();
        } catch (Exception e) {
            testText = "테스트를 시작하지 못했어요 (다른 앱이 마이크를 쓰는 중일 수 있어요)";
            testing = false;
            return;
        }
        short[] buf = new short[min / 2];
        long end = System.currentTimeMillis() + 20000; // 최대 20초
        while (testing && System.currentTimeMillis() < end) {
            int n = rec.read(buf, 0, buf.length);
            if (n <= 0) continue;
            double s = 0;
            for (int i = 0; i < n; i++) s += (double) buf[i] * buf[i];
            int lv = (int) Math.sqrt(s / n);
            AudioDeviceInfo d = rec.getRoutedDevice();
            testText = "들어오는 마이크: " + describe(d) + "\n소리 크기: " + lv + "  " + bar(lv);
        }
        try { rec.stop(); } catch (Exception ignored) { }
        rec.release();
        testing = false;
    }

    private static String bar(int lv) {
        int k = Math.min(20, lv / 150);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < k; i++) sb.append('■');
        return sb.toString();
    }

    private static String describe(AudioDeviceInfo d) {
        if (d == null) return "알 수 없음";
        int t = d.getType();
        String kind;
        if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) kind = "블루투스 이어폰 마이크 ✅";
        else if (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET) kind = "블루투스 이어폰 마이크(LE) ✅";
        else if (t == AudioDeviceInfo.TYPE_BUILTIN_MIC) kind = "폰 내장 마이크";
        else if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET) kind = "유선 이어폰 마이크";
        else if (t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET) kind = "USB 마이크";
        else kind = "기타(" + t + ")";
        return kind + " - " + d.getProductName();
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            boolean on = BtMicService.running;
            toggleBtn.setText(on ? "끄기" : "켜기");
            statusView.setText("상태: " + BtMicService.status);
            testBtn.setText(testing ? "테스트 멈추기" : "테스트 시작");
            testView.setText(testText);
            ui.postDelayed(this, 300);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
        testing = false;
    }

    private void askPermissions() {
        List<String> p = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            p.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            p.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!p.isEmpty()) requestPermissions(p.toArray(new String[0]), 10);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
