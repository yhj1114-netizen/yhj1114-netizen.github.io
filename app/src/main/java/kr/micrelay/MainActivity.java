package kr.micrelay;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private Spinner micSpinner, outSpinner;
    private final List<AudioDeviceInfo> outs = new ArrayList<>();
    private boolean loading = false;
    private TextView status, gainLabel, gateLabel, holdLabel, meter;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Button startBtn;
    private final List<AudioDeviceInfo> mics = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = dp(20);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("마이크 릴레이");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView help = new TextView(this);
        help.setText("아이 옷깃의 무선 마이크 소리를 블루투스 이어폰으로 들려줘요.\n"
                + "1) 블루투스 이어폰 연결  2) 무선 마이크 수신기를 폰에 꽂기\n"
                + "3) 아래에서 마이크와 출력 장치 고르기  4) 시작");
        help.setTextSize(15);
        help.setPadding(0, dp(8), 0, dp(16));
        root.addView(help);

        root.addView(label("입력 마이크"));
        micSpinner = new Spinner(this);
        root.addView(micSpinner, full());

        root.addView(label("소리 출력 장치"));
        outSpinner = new Spinner(this);
        root.addView(outSpinner, full());

        micSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (loading) return;
                RelayService.inDeviceId = (pos > 0 && pos - 1 < mics.size()) ? mics.get(pos - 1).getId() : -1;
            }
            public void onNothingSelected(AdapterView<?> p) { }
        });
        outSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (loading) return;
                RelayService.outDeviceId = (pos > 0 && pos - 1 < outs.size()) ? outs.get(pos - 1).getId() : -1;
            }
            public void onNothingSelected(AdapterView<?> p) { }
        });

        Button refresh = new Button(this);
        refresh.setText("장치 목록 새로고침");
        refresh.setOnClickListener(v -> loadMics());
        root.addView(refresh, full());

        gainLabel = label("");
        root.addView(gainLabel);
        SeekBar gainBar = new SeekBar(this);
        gainBar.setMax(70); // 1.0x ~ 8.0x
        gainBar.setProgress(Math.round((RelayService.gain - 1f) * 10));
        updateGainLabel();
        gainBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                RelayService.gain = 1f + p / 10f;
                updateGainLabel();
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        root.addView(gainBar, full());

        CheckBox wind = new CheckBox(this);
        wind.setText("바람 소리(저음) 줄이기");
        wind.setTextSize(16);
        wind.setChecked(RelayService.windCut);
        wind.setOnCheckedChangeListener((c, on) -> RelayService.windCut = on);
        root.addView(wind);

        CheckBox gate = new CheckBox(this);
        gate.setText("자동 음소거 (말할 때만 들리게)");
        gate.setTextSize(16);
        gate.setChecked(RelayService.gateOn);
        gate.setOnCheckedChangeListener((c, on) -> RelayService.gateOn = on);
        root.addView(gate);

        gateLabel = label("");
        root.addView(gateLabel);
        SeekBar gateBar = new SeekBar(this);
        gateBar.setMax(100); // 기준 100 ~ 5100
        gateBar.setProgress(Math.round((RelayService.gateThreshold - 100f) / 50f));
        updateGateLabel();
        gateBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                RelayService.gateThreshold = 100f + p * 50f;
                updateGateLabel();
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        root.addView(gateBar, full());

        holdLabel = label("");
        root.addView(holdLabel);
        SeekBar holdBar = new SeekBar(this);
        holdBar.setMax(28); // 0.2초 ~ 3.0초 (0.1초 단위)
        holdBar.setProgress(Math.round((RelayService.holdMs - 200) / 100f));
        updateHoldLabel();
        holdBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                RelayService.holdMs = 200 + p * 100;
                updateHoldLabel();
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        root.addView(holdBar, full());

        meter = new TextView(this);
        meter.setTextSize(15);
        meter.setPadding(0, dp(4), 0, 0);
        root.addView(meter);

        startBtn = new Button(this);
        startBtn.setTextSize(20);
        startBtn.setOnClickListener(v -> toggle());
        LinearLayout.LayoutParams sp = full();
        sp.topMargin = dp(16);
        root.addView(startBtn, sp);

        status = new TextView(this);
        status.setTextSize(15);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(12), 0, 0);
        root.addView(status);

        TextView note = new TextView(this);
        note.setText("\n시작하면 화면을 꺼도 계속 전달돼요. 멈출 때는 이 버튼이나 알림의 '중지'를 누르세요.\n"
                + "송신기를 손가락으로 톡톡 두드려서 이어폰에 소리가 나면 무선 마이크가 제대로 잡힌 거예요.");
        note.setTextSize(13);
        root.addView(note);

        TextView gateHelp = new TextView(this);
        gateHelp.setText("\n자동 음소거 기준 맞추는 법: 시작한 뒤 조용히 있을 때 '현재 입력' 숫자를 보고, "
                + "기준을 그보다 조금 높게 올리세요. 바람이 셀 때 계속 열리면 기준을 더 올리면 돼요.\n"
                + "유지 시간: 말이 중간에 끊기면 늘리고, 말이 끝난 뒤 바람 소리가 오래 들리면 줄이세요.");
        gateHelp.setTextSize(13);
        root.addView(gateHelp);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        askPermissions();
        loadMics();
        refreshButton();

        // 이어폰을 연결하거나 수신기를 꽂으면 목록을 자동으로 갱신
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        am.registerAudioDeviceCallback(new AudioDeviceCallback() {
            public void onAudioDevicesAdded(AudioDeviceInfo[] d) { loadMics(); }
            public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { loadMics(); }
        }, null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshButton();
    }

    private void toggle() {
        if (RelayService.running) {
            startService(new Intent(this, RelayService.class).setAction(RelayService.ACTION_STOP));
            RelayService.running = false;
        } else {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                askPermissions();
                status.setText("마이크 권한을 허용해 주세요");
                return;
            }
            Intent i = new Intent(this, RelayService.class);
            startForegroundService(i);
            RelayService.running = true;
        }
        refreshButton();
    }

    private void refreshButton() {
        boolean on = RelayService.running;
        startBtn.setText(on ? "중지" : "시작");
        status.setText(on ? "전달 중이에요" : "멈춰 있어요");
    }

    private void loadMics() {
        loading = true;
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        // 입력 목록
        mics.clear();
        List<String> names = new ArrayList<>();
        names.add("자동 (폰이 정한 기본 마이크)");
        int inSel = 0, usbIndex = -1, btMicIndex = -1;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            String type = typeName(d.getType());
            if (type == null) continue;
            mics.add(d);
            names.add(type + " - " + d.getProductName());
            if (d.getId() == RelayService.inDeviceId) inSel = names.size() - 1;
            if (usbIndex < 0 && isUsb(d.getType())) usbIndex = names.size() - 1;
            if (btMicIndex < 0 && isBtMic(d.getType())) btMicIndex = names.size() - 1;
        }
        if (inSel == 0 && usbIndex > 0) inSel = usbIndex;      // USB 마이크가 있으면 자동 선택
        if (inSel == 0 && btMicIndex > 0) inSel = btMicIndex;  // 없으면 블루투스 이어폰 마이크
        micSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, names));
        micSpinner.setSelection(inSel);
        RelayService.inDeviceId = inSel > 0 ? mics.get(inSel - 1).getId() : -1;

        // 출력 목록
        outs.clear();
        List<String> outNames = new ArrayList<>();
        outNames.add("자동 (폰이 정한 기본 출력)");
        int outSel = 0, btIndex = -1;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            String type = outTypeName(d.getType());
            if (type == null) continue;
            outs.add(d);
            outNames.add(type + " - " + d.getProductName());
            if (d.getId() == RelayService.outDeviceId) outSel = outNames.size() - 1;
            if (btIndex < 0 && isBtOut(d.getType())) btIndex = outNames.size() - 1;
        }
        if (outSel == 0 && btIndex > 0) outSel = btIndex; // 블루투스 이어폰이 있으면 자동 선택
        outSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, outNames));
        outSpinner.setSelection(outSel);
        RelayService.outDeviceId = outSel > 0 ? outs.get(outSel - 1).getId() : -1;

        micSpinner.post(() -> loading = false);
    }

    private static boolean isBtOut(int t) {
        return t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET);
    }

    private static String outTypeName(int t) {
        if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return "블루투스 이어폰/스피커";
        if (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET) return "블루투스 이어폰(LE)";
        if (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_SPEAKER) return "블루투스 스피커(LE)";
        if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET) return "유선 이어폰";
        if (t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_USB_DEVICE) return "USB 오디오";
        if (t == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return "폰 스피커";
        if (t == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) return "폰 수화부(귀에 대는 곳)";
        return null;
    }

    private static boolean isUsb(int t) {
        return t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET
                || t == AudioDeviceInfo.TYPE_USB_ACCESSORY;
    }

    private static String typeName(int t) {
        if (isUsb(t)) return "USB 마이크 (무선 마이크 수신기)";
        if (t == AudioDeviceInfo.TYPE_BUILTIN_MIC) return "폰 내장 마이크";
        if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET) return "유선 이어폰 마이크";
        if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return "블루투스 이어폰 마이크(통화 모드)";
        if (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET) return "블루투스 이어폰 마이크(LE)";
        return null;
    }

    static boolean isBtMic(int t) {
        return t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET);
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

    private final Runnable tick = new Runnable() {
        public void run() {
            if (RelayService.running) {
                int lv = Math.round(RelayService.inputLevel);
                String state = !RelayService.gateOn ? "항상 켜짐"
                        : (RelayService.gateOpen ? "말소리 → 들림" : "조용함 → 음소거");
                meter.setText("현재 입력: " + lv + "   (" + state + ")\n연결 상태: " + RelayService.routeInfo);
            } else {
                meter.setText("현재 입력: 시작하면 표시돼요");
            }
            ui.postDelayed(this, 200);
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        ui.post(tick);
    }

    @Override
    protected void onStop() {
        ui.removeCallbacks(tick);
        super.onStop();
    }

    private void updateHoldLabel() {
        holdLabel.setText(String.format("유지 시간: %.1f초  (조용해진 뒤 열어두는 시간)",
                RelayService.holdMs / 1000f));
    }

    private void updateGateLabel() {
        gateLabel.setText("자동 음소거 기준: " + Math.round(RelayService.gateThreshold)
                + "  (높을수록 큰 소리만 통과)");
    }

    private void updateGainLabel() {
        gainLabel.setText(String.format("소리 키우기: %.1f배", RelayService.gain));
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(14), 0, dp(4));
        return t;
    }

    private LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
