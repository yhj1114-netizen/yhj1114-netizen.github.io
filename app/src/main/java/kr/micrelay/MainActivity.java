package kr.micrelay;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

    private Spinner micSpinner;
    private TextView status, gainLabel;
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
                + "3) 아래에서 마이크 고르기  4) 시작");
        help.setTextSize(15);
        help.setPadding(0, dp(8), 0, dp(16));
        root.addView(help);

        root.addView(label("입력 마이크"));
        micSpinner = new Spinner(this);
        root.addView(micSpinner, full());

        Button refresh = new Button(this);
        refresh.setText("마이크 목록 새로고침");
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

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        askPermissions();
        loadMics();
        refreshButton();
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
            int id = -1;
            int pos = micSpinner.getSelectedItemPosition();
            if (pos > 0 && pos - 1 < mics.size()) id = mics.get(pos - 1).getId();
            Intent i = new Intent(this, RelayService.class).putExtra(RelayService.EXTRA_DEVICE_ID, id);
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
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        mics.clear();
        List<String> names = new ArrayList<>();
        names.add("자동 (폰이 정한 기본 마이크)");
        int usbIndex = -1;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            String type = typeName(d.getType());
            if (type == null) continue;
            mics.add(d);
            names.add(type + " - " + d.getProductName());
            if (usbIndex < 0 && isUsb(d.getType())) usbIndex = names.size() - 1;
        }
        ArrayAdapter<String> ad = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, names);
        micSpinner.setAdapter(ad);
        if (usbIndex > 0) micSpinner.setSelection(usbIndex); // USB 마이크가 있으면 자동 선택
    }

    private static boolean isUsb(int t) {
        return t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET
                || t == AudioDeviceInfo.TYPE_USB_ACCESSORY;
    }

    private static String typeName(int t) {
        if (isUsb(t)) return "USB 마이크 (무선 마이크 수신기)";
        if (t == AudioDeviceInfo.TYPE_BUILTIN_MIC) return "폰 내장 마이크";
        if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET) return "유선 이어폰 마이크";
        if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return "블루투스 마이크(통화 모드)";
        return null;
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
