package kr.livetr;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 블루투스 이어폰 마이크로 들어오는 말(예: 회의 헤드셋 소리)을
 * 계속 받아 적고, 바로 번역해서 화면 자막으로 보여주는 앱.
 */
public class MainActivity extends Activity {

    // 화면 이름, 음성인식 언어 코드, 번역(ML Kit) 언어 코드
    private static final String[][] LANGS = {
            {"영어", "en-US", "en"},
            {"한국어", "ko-KR", "ko"},
            {"일본어", "ja-JP", "ja"},
            {"중국어(간체)", "zh-CN", "zh"},
            {"스페인어", "es-ES", "es"},
            {"프랑스어", "fr-FR", "fr"},
            {"독일어", "de-DE", "de"},
            {"베트남어", "vi-VN", "vi"},
            {"태국어", "th-TH", "th"},
            {"인도네시아어", "id-ID", "id"},
            {"러시아어", "ru-RU", "ru"},
            {"이탈리아어", "it-IT", "it"},
            {"포르투갈어", "pt-BR", "pt"},
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private AudioManager am;

    private Spinner srcSpin, tgtSpin;
    private CheckBox btMicBox;
    private Button startBtn, settingsBtn, miniStart;
    private LinearLayout controls, miniBar;
    private Button jumpBtn;
    private boolean follow = true;            // 최신 자막 따라가기
    private boolean programmaticScroll = false;
    private TextView statusView, levelView, transcriptView, liveView;
    private ScrollView scroll;

    private SpeechRecognizer recognizer;
    private Translator translator;
    private boolean listening = false;
    private boolean modelReady = false;
    private int textSize = 22;

    private final SpannableStringBuilder transcript = new SpannableStringBuilder();

    // Gemini 번역 설정
    private SharedPreferences prefs;
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final ExecutorService audioNet = Executors.newFixedThreadPool(3);  // 소리 덩어리는 동시에 여러 개 보냄
    private final LinkedList<String[]> context = new LinkedList<>(); // 최근 {원문, 번역}
    private volatile String lastGeminiError = "";
    private long lastFailAt = 0;

    // Gemini 듣기 모드 (Gemini가 소리를 직접 듣고 받아 적기 + 번역)
    private volatile boolean audioRunning = false;
    private Thread audioThread;
    private long lastLevelUi = 0;
    private int segSent = 0, segDone = 0, segFail = 0;
    private volatile float dbgFloor = 0, dbgRms = 0;
    private String liveSrc = "";
    // 잠깐 끊긴 말을 한 문단으로 모아 두는 곳
    private String pending = "";     // 인식이 끝난 조각들
    private String partial = "";     // 지금 말하는 중인 조각
    private long lastHeard = 0;
    private static final int MAX_PARAGRAPH = 600;   // 너무 길면 끊어서 번역
    private String liveTr = "";
    private boolean partialBusy = false;
    private long lastPartialTr = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        if (!prefs.getBoolean("migrated13", false)) {
            if (OLD_DEFAULT.equals(prefs.getString("model", ""))) prefs.edit().putString("model", DEFAULT_MODEL).apply();
            prefs.edit().putBoolean("migrated13", true).apply();
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(8), dp(4), dp(8), dp(4));

        // ── 위쪽 메뉴 (접을 수 있음) ──
        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);

        // 1줄: 언어 선택 + 설정
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        String[] names = new String[LANGS.length];
        for (int i = 0; i < LANGS.length; i++) names[i] = LANGS[i][0];
        srcSpin = new Spinner(this);
        srcSpin.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        srcSpin.setSelection(0);
        tgtSpin = new Spinner(this);
        tgtSpin.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        tgtSpin.setSelection(1);
        TextView arrow = new TextView(this);
        arrow.setText("→");
        arrow.setTextSize(16);
        settingsBtn = smallButton("⚙", v -> showSettings());
        langRow.addView(srcSpin, new LinearLayout.LayoutParams(0, dp(40), 1));
        langRow.addView(arrow);
        langRow.addView(tgtSpin, new LinearLayout.LayoutParams(0, dp(40), 1));
        langRow.addView(settingsBtn, new LinearLayout.LayoutParams(-2, dp(40)));
        controls.addView(langRow);

        AdapterView.OnItemSelectedListener langChanged = new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (listening) { stopAll(); setStatus("언어가 바뀌어서 멈췄어요. 다시 시작을 눌러 주세요."); }
            }
            public void onNothingSelected(AdapterView<?> p) { }
        };
        srcSpin.setOnItemSelectedListener(langChanged);
        tgtSpin.setOnItemSelectedListener(langChanged);

        // 블루투스 마이크 선택은 설정 창으로 옮김 (화면에는 안 보임)
        btMicBox = new CheckBox(this);
        btMicBox.setChecked(prefs.getBoolean("btmic", true));

        // 2줄: 시작 + 작은 버튼들
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        startBtn = smallButton("▶ 시작", v -> { if (listening) stopAll(); else startAll(); });
        startBtn.setTextSize(16);
        btnRow.addView(startBtn, new LinearLayout.LayoutParams(0, dp(40), 2));
        btnRow.addView(smallButton("가−", v -> { textSize = Math.max(14, textSize - 2); saveSize(); render(); }),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        btnRow.addView(smallButton("가+", v -> { textSize = Math.min(48, textSize + 2); saveSize(); render(); }),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        btnRow.addView(smallButton("지우기", v -> { transcript.clear(); follow = true; jumpBtn.setVisibility(View.GONE); render(); }),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        btnRow.addView(smallButton("넓게", v -> setControlsVisible(false)),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        controls.addView(btnRow);

        // 3줄: 상태 (한 줄) + 입력 막대
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusView = new TextView(this);
        statusView.setTextSize(12);
        statusView.setSingleLine(true);
        statusView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusView.setOnClickListener(v -> {   // 눌러서 전체 문구 보기
            boolean one = statusView.getMaxLines() == 1;
            statusView.setSingleLine(!one);
            statusView.setMaxLines(one ? 6 : 1);
        });
        levelView = new TextView(this);
        levelView.setTextSize(10);
        levelView.setSingleLine(true);
        statusRow.addView(statusView, new LinearLayout.LayoutParams(0, -2, 1));
        statusRow.addView(levelView, new LinearLayout.LayoutParams(dp(90), -2));
        controls.addView(statusRow);
        root.addView(controls);

        // 메뉴를 접었을 때 보이는 아주 얇은 줄
        miniBar = new LinearLayout(this);
        miniBar.setOrientation(LinearLayout.HORIZONTAL);
        miniStart = smallButton("■ 멈춤", v -> { if (listening) stopAll(); else startAll(); });
        miniStart.setTextSize(12);
        Button showMenu = smallButton("메뉴 ▾", v -> setControlsVisible(true));
        showMenu.setTextSize(12);
        miniBar.addView(miniStart, new LinearLayout.LayoutParams(0, dp(30), 1));
        miniBar.addView(showMenu, new LinearLayout.LayoutParams(0, dp(30), 1));
        miniBar.setVisibility(View.GONE);
        root.addView(miniBar);

        updateSettingsLabel();
        textSize = prefs.getInt("size", textSize);

        // ── 번역 화면 (남은 공간 전부) ──
        scroll = new ScrollView(this);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(4), dp(6), dp(4), dp(20));
        transcriptView = new TextView(this);
        transcriptView.setTextIsSelectable(true);
        liveView = new TextView(this);
        inner.addView(transcriptView);
        inner.addView(liveView);
        scroll.addView(inner);

        // 위로 올려 읽는 중이면 자동으로 안 내려감. 맨 아래로 내리면 다시 따라감.
        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.addView(scroll, new android.widget.FrameLayout.LayoutParams(-1, -1));
        jumpBtn = smallButton("▼ 최신으로", v -> { follow = true; jumpBtn.setVisibility(View.GONE); scrollToEnd(); });
        jumpBtn.setTextSize(14);
        android.widget.FrameLayout.LayoutParams jp = new android.widget.FrameLayout.LayoutParams(-2, dp(40),
                android.view.Gravity.BOTTOM | android.view.Gravity.END);
        jp.setMargins(0, 0, dp(8), dp(8));
        jumpBtn.setVisibility(View.GONE);
        frame.addView(jumpBtn, jp);
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));

        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            if (programmaticScroll) return;
            boolean bottom = isAtBottom();
            if (bottom) { follow = true; jumpBtn.setVisibility(View.GONE); }
            else if (y < oy) { follow = false; }   // 손가락으로 위로 올림
        });

        setContentView(root);
        setStatus("언어를 고르고 '시작'을 눌러 주세요. 이어폰 한쪽을 헤드셋 안쪽 귀에 끼우면 돼요.");

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 10);
        }
    }

    // ───────── 시작 / 멈춤 ─────────

    private void startAll() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 10);
            return;
        }
        if (playbackMode()) {
            if (Build.VERSION.SDK_INT < 29) { setStatus("폰 소리 번역은 안드로이드 10 이상에서만 돼요"); return; }
            boolean needGemini = audioModeOn() || Build.VERSION.SDK_INT < 33;
            if (needGemini && prefs.getString("key", "").trim().isEmpty()) {
                setStatus("이 폰에서는 폰 소리 번역에 Gemini 키가 필요해요. ⚙ 설정에서 키를 넣어 주세요.");
                return;
            }
            prepareTranslator();
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 11);
            }
            listening = true;
            refreshStartLabels();
            closeBtMic();
            context.clear();
            setStatus("다음 창에서 '시작'(또는 '전체 화면/앱 하나')을 눌러 주세요");
            android.media.projection.MediaProjectionManager mpm =
                    (android.media.projection.MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(mpm.createScreenCaptureIntent(), 77);
            return;
        }
        boolean audioMode = audioModeOn();
        if (prefs.getBoolean("audioMode", false) && !audioMode) {
            setStatus("Gemini 듣기 모드는 API 키가 필요해요. 폰 음성 인식으로 시작할게요.");
        }
        if (!audioMode && !SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("이 폰에서 음성 인식을 쓸 수 없어요. 'Google' 앱과 '음성 인식 및 합성' 설정을 확인해 주세요.");
            return;
        }
        listening = true;
        refreshStartLabels();

        if (btMicBox.isChecked()) {
            boolean ok = openBtMic();
            setStatus(ok ? "블루투스 이어폰 마이크 연결됨" : "블루투스 이어폰 마이크를 찾지 못해서 폰 마이크로 들어요");
        } else {
            closeBtMic();
        }

        context.clear();
        if (audioMode) {
            ui.postDelayed(this::startAudio, 600); // 블루투스 통화 연결이 열릴 시간
            return;
        }
        prepareTranslator();
        ui.postDelayed(this::startListening, 500); // 블루투스 통화 연결이 열릴 시간
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 77) return;
        if (res != RESULT_OK || data == null) {
            listening = false;
            refreshStartLabels();
            setStatus("허용하지 않아서 시작하지 못했어요");
            return;
        }
        CaptureService.onReady = () -> ui.post(() -> {
            if (!listening) return;
            if (audioModeOn() || Build.VERSION.SDK_INT < 33) {
                startAudio();
                setStatus("폰 소리 듣는 중 (Gemini 듣기) – 유튜브로 가서 영상을 틀어 주세요");
            } else {
                pbQuickFails = 0;
                useOnDevice = false;
                startPlaybackCapture();
                startListening();
                setStatus("폰 소리 듣는 중 (폰 음성 인식) – 유튜브로 가서 영상을 틀어 주세요");
            }
        });
        CaptureService.onFail = () -> ui.post(() -> {
            listening = false;
            refreshStartLabels();
            setStatus("폰 소리를 받을 권한을 얻지 못했어요");
        });
        Intent svc = new Intent(this, CaptureService.class)
                .putExtra("code", res).putExtra("data", data);
        startForegroundService(svc);
    }

    private void stopAll() {
        listening = false;
        refreshStartLabels();
        ui.removeCallbacksAndMessages(null);
        if (recognizer != null) {
            try { recognizer.cancel(); recognizer.destroy(); } catch (Exception ignored) { }
            recognizer = null;
        }
        stopAudio();
        stopPlaybackCapture();
        if (playbackMode() || CaptureService.projection != null) {
            ui.postDelayed(() -> stopService(new Intent(this, CaptureService.class)), 300);
        }
        closeBtMic();
        String rest = join(pending, partial);
        if (!rest.isEmpty()) commit(rest);
        pending = ""; partial = "";
        liveSrc = ""; liveTr = "";
        levelView.setText("");
        setStatus("멈췄어요");
        render();
    }

    @Override
    protected void onDestroy() {
        stopAll();
        if (translator != null) translator.close();
        super.onDestroy();
    }

    // ───────── 블루투스 이어폰 마이크 ─────────

    private boolean openBtMic() {
        try { am.setMode(AudioManager.MODE_IN_COMMUNICATION); } catch (Exception ignored) { }
        if (Build.VERSION.SDK_INT >= 31) {
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                int t = d.getType();
                if ((t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == AudioDeviceInfo.TYPE_BLE_HEADSET)
                        && am.setCommunicationDevice(d)) return true;
            }
        }
        try {
            am.startBluetoothSco();
            am.setBluetoothScoOn(true);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void closeBtMic() {
        try { if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice(); } catch (Exception ignored) { }
        try { am.setBluetoothScoOn(false); am.stopBluetoothSco(); } catch (Exception ignored) { }
        try { am.setMode(AudioManager.MODE_NORMAL); } catch (Exception ignored) { }
    }

    /** 다른 앱(음성 인식 서비스 등)이 경로를 바꿔 놓으면 다시 이어폰으로 돌려놓기 */
    private void keepBtMic() {
        if (!btMicBox.isChecked() || Build.VERSION.SDK_INT < 31) return;
        AudioDeviceInfo cur = am.getCommunicationDevice();
        boolean bt = cur != null && (cur.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || cur.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET);
        if (!bt || am.getMode() != AudioManager.MODE_IN_COMMUNICATION) openBtMic();
    }

    // ───────── 번역 ─────────

    private String srcCode() { return LANGS[srcSpin.getSelectedItemPosition()][2]; }
    private String tgtCode() { return LANGS[tgtSpin.getSelectedItemPosition()][2]; }
    private String srcTag() { return LANGS[srcSpin.getSelectedItemPosition()][1]; }

    private void prepareTranslator() {
        if (translator != null) { translator.close(); translator = null; }
        modelReady = false;
        if (srcCode().equals(tgtCode())) { modelReady = true; return; }
        translator = Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(srcCode())
                .setTargetLanguage(tgtCode())
                .build());
        final Translator t = translator;
        setStatus("번역 준비 중… (처음 한 번은 언어별 번역 파일 약 30MB를 내려받아요)");
        t.downloadModelIfNeeded(new DownloadConditions.Builder().build())
                .addOnSuccessListener(v -> {
                    if (t != translator) return;
                    modelReady = true;
                    setStatus("듣는 중이에요");
                })
                .addOnFailureListener(e -> {
                    if (t != translator) return;
                    setStatus("번역 파일을 받지 못했어요. 인터넷 연결을 확인해 주세요. (원문 자막은 계속 나와요)");
                });
    }

    private interface Done { void on(String s); }

    private void translate(String text, Done done) {
        if (srcCode().equals(tgtCode())) { done.on(text); return; }
        if (translator == null || !modelReady) { done.on(null); return; }
        translator.translate(text)
                .addOnSuccessListener(done::on)
                .addOnFailureListener(e -> done.on(null));
    }

    // ───────── 음성 인식 (끊기면 바로 다시 시작해서 계속 듣기) ─────────

    private void startListening() {
        if (!listening) return;
        if (playbackMode()) { startPlaybackSession(); return; }
        keepBtMic();
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(listener);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, srcTag());
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 10000);
        try {
            recognizer.startListening(i);
        } catch (Exception e) {
            restart(500, true);
        }
    }

    private void restart(long delay, boolean recreate) {
        if (!listening) return;
        if (recreate && recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) { }
            recognizer = null;
        }
        ui.postDelayed(this::startListening, delay);
    }

    private final RecognitionListener listener = new RecognitionListener() {
        public void onReadyForSpeech(Bundle p) {
            if (modelReady && System.currentTimeMillis() - lastFailAt > 15000)
                setStatus(geminiOn() ? "듣는 중이에요 (Gemini 번역)" : "듣는 중이에요 (폰 내장 번역)");
        }
        public void onBeginningOfSpeech() { }
        public void onRmsChanged(float db) {
            int k = Math.max(0, Math.min(20, (int) ((db + 2) * 1.5f)));
            StringBuilder sb = new StringBuilder("입력 ");
            for (int j = 0; j < k; j++) sb.append('▮');
            levelView.setText(sb);
        }
        public void onBufferReceived(byte[] buf) { }
        public void onEndOfSpeech() { }

        public void onError(int error) {
            if (!listening) return;
            if (playbackMode() && handlePlaybackError(error)) return;
            switch (error) {
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                    stopAll();
                    setStatus("마이크 권한이 필요해요");
                    return;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                case SpeechRecognizer.ERROR_CLIENT:
                case SpeechRecognizer.ERROR_SERVER_DISCONNECTED:
                    restart(400, true);
                    return;
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                case SpeechRecognizer.ERROR_SERVER:
                    setStatus("인터넷 연결이 불안정해요. 다시 시도하는 중…");
                    restart(1500, false);
                    return;
                case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
                case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                    stopAll();
                    setStatus("이 언어는 음성 인식이 지원되지 않아요. 폰 설정에서 음성 인식 언어를 내려받아 주세요.");
                    return;
                default: // 말이 없었거나(no match / timeout) 그 밖의 경우: 그냥 다시 듣기
                    if (!partial.isEmpty()) { pending = join(pending, partial); partial = ""; updateLive(false); }
                    scheduleFlush();
                    restart(100, false);
            }
        }

        public void onPartialResults(Bundle r) {
            String s = first(r);
            if (s == null || s.isEmpty()) return;
            partial = s;
            lastHeard = System.currentTimeMillis();
            updateLive(true);
        }

        public void onResults(Bundle r) {
            String s = first(r);
            if (s == null || s.isEmpty()) s = partial;
            partial = "";
            if (s != null && !s.isEmpty()) {
                pending = join(pending, s);
                lastHeard = System.currentTimeMillis();
            }
            updateLive(true);
            scheduleFlush();
            restart(50, false);
        }

        public void onEvent(int type, Bundle p) { }

        // 안드로이드 13+: 끊지 않고 계속 듣는 '구간' 결과 (폰 소리 모드)
        public void onSegmentResults(Bundle r) {
            String s = first(r);
            if (s == null || s.isEmpty()) s = partial;
            partial = "";
            if (s != null && !s.isEmpty()) {
                pending = join(pending, s);
                lastHeard = System.currentTimeMillis();
                pbQuickFails = 0;
            }
            updateLive(true);
            scheduleFlush();
        }

        public void onEndOfSegmentedSession() {
            restart(50, false);
        }
    };

    // ───────── Gemini 듣기 모드 ─────────

    /** 소리 출처: bt(이어폰 마이크) / phone(폰 마이크) / playback(폰에서 재생되는 소리) */
    private String srcMode() {
        return prefs.getString("srcMode", prefs.getBoolean("btmic", true) ? "bt" : "phone");
    }

    private boolean playbackMode() { return "playback".equals(srcMode()); }

    private boolean audioModeOn() {
        return prefs.getBoolean("audioMode", false) && !prefs.getString("key", "").trim().isEmpty();
    }

    private void startAudio() {
        if (!listening) return;
        audioRunning = true;
        segSent = 0; segDone = 0; segFail = 0;
        audioThread = new Thread(this::recordLoop, "gemini-audio");
        audioThread.start();
        setStatus("듣는 중이에요 (Gemini 듣기 – 말이 끊기면 몇 초 뒤 자막이 나와요)");
    }

    private void stopAudio() {
        audioRunning = false;
        audioThread = null;
    }

    private static final int SR = 16000;

    /** 이어폰 마이크 소리를 받아, 말소리 덩어리(쉬는 곳에서 끊음)마다 Gemini로 보낸다 */
    private void recordLoop() {
        boolean playback = playbackMode();
        boolean bt = !playback && btMicBox.isChecked();
        int min = android.media.AudioRecord.getMinBufferSize(SR,
                android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT);
        android.media.AudioRecord rec;
        try {
            if (playback) {
                rec = createPlaybackRecord();
                rec.startRecording();
            } else
            rec = new android.media.AudioRecord(
                    bt ? android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION
                       : android.media.MediaRecorder.AudioSource.MIC,
                    SR, android.media.AudioFormat.CHANNEL_IN_MONO,
                    android.media.AudioFormat.ENCODING_PCM_16BIT, Math.max(min, SR) * 2);
            if (bt) {
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                    int t = d.getType();
                    if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                            || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET)) {
                        rec.setPreferredDevice(d);
                        break;
                    }
                }
            }
            if (!playback) rec.startRecording();
        } catch (Exception e) {
            ui.post(() -> setStatus("소리를 받지 못했어요: " + shorten(e.getMessage())));
            return;
        }

        final int frame = SR * 30 / 1000;              // 30ms
        short[] buf = new short[frame];
        java.io.ByteArrayOutputStream seg = new java.io.ByteArrayOutputStream();
        java.util.ArrayDeque<byte[]> preroll = new java.util.ArrayDeque<>();
        float floor = 300f;
        boolean inSpeech = false;
        int silenceMs = 0, speechMs = 0, segMs = 0;
        int gap = Math.max(500, gapMs() / 3);           // 이만큼 조용하면 한 덩어리 끝
        final int maxSeg = 8000;                         // 최대 8초마다 끊어서 보냄
        long lastLive = 0;

        while (audioRunning) {
            int got = 0;
            while (got < frame && audioRunning) {
                int r = rec.read(buf, got, frame - got);
                if (r <= 0) break;
                got += r;
            }
            if (got < frame) continue;
            double sum = 0;
            for (short v : buf) sum += (double) v * v;
            float rms = (float) Math.sqrt(sum / frame);
            // 주변 소음 크기: 조용해지면 빨리 내려가고, 시끄러우면 아주 천천히 올라감
            // (회의 소리가 계속 나도 결국 '쉬는 순간'을 찾아낼 수 있게)
            if (rms < floor) floor = floor * 0.8f + rms * 0.2f;
            else floor += (rms - floor) * 0.004f;
            float thr = Math.max(floor * 1.8f, 150f);
            boolean voiced = rms > thr;
            dbgFloor = floor; dbgRms = rms;

            byte[] bytes = toBytes(buf);
            long now = System.currentTimeMillis();
            if (now - lastLevelUi > 150) {
                lastLevelUi = now;
                final int k = Math.max(0, Math.min(20, (int) (rms / 150)));
                ui.post(() -> {
                    StringBuilder sb = new StringBuilder("입력 ");
                    for (int j = 0; j < k; j++) sb.append('▮');
                    levelView.setText(sb);
                });
            }

            if (!inSpeech) {
                preroll.addLast(bytes);
                if (preroll.size() > 10) preroll.removeFirst();      // 앞부분 0.3초 보존
                if (voiced) {
                    inSpeech = true;
                    seg.reset();
                    for (byte[] p : preroll) seg.write(p, 0, p.length);
                    segMs = preroll.size() * 30;
                    preroll.clear();
                    silenceMs = 0;
                    speechMs = 30;
                }
            } else {
                seg.write(bytes, 0, bytes.length);
                segMs += 30;
                if (voiced) { speechMs += 30; silenceMs = 0; } else silenceMs += 30;
                if (now - lastLive > 500) {
                    lastLive = now;
                    final int sec = segMs / 1000;
                    ui.post(() -> { liveSrc = "🎙 듣는 중… " + sec + "초"; liveTr = ""; render(); showAudioStatus(); });
                }
                if (silenceMs >= gap || segMs >= maxSeg) {
                    if (speechMs >= 400) emitSegment(seg.toByteArray());
                    seg.reset();
                    inSpeech = segMs >= maxSeg && voiced;    // 길어서 끊은 경우 계속 이어 듣기
                    segMs = 0; speechMs = inSpeech ? 30 : 0; silenceMs = 0;
                    if (!inSpeech) ui.post(() -> { liveSrc = ""; render(); });
                }
            }
        }
        if (inSpeech && speechMs >= 400) emitSegment(seg.toByteArray());
        try { rec.stop(); } catch (Exception ignored) { }
        rec.release();
        ui.post(() -> { liveSrc = ""; render(); });
    }

    // ───────── 폰 소리 → 폰 음성 인식 (안드로이드 13+) ─────────

    private android.media.AudioRecord pbRec;
    private Thread pbThread;
    private volatile boolean pbRunning = false;
    private volatile java.io.OutputStream pbOut;
    private android.os.ParcelFileDescriptor pbReadSide;
    private boolean useOnDevice = false;
    private int pbQuickFails = 0;
    private long pbSessionStart = 0;

    private android.media.AudioRecord createPlaybackRecord() throws Exception {
        android.media.projection.MediaProjection mp = CaptureService.projection;
        if (mp == null) throw new Exception("폰 소리 권한이 없어요");
        int min = android.media.AudioRecord.getMinBufferSize(SR,
                android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT);
        android.media.AudioPlaybackCaptureConfiguration cfg =
                new android.media.AudioPlaybackCaptureConfiguration.Builder(mp)
                        .addMatchingUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(android.media.AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(android.media.AudioAttributes.USAGE_UNKNOWN)
                        .build();
        return new android.media.AudioRecord.Builder()
                .setAudioFormat(new android.media.AudioFormat.Builder()
                        .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SR)
                        .setChannelMask(android.media.AudioFormat.CHANNEL_IN_MONO)
                        .build())
                .setBufferSizeInBytes(Math.max(min, SR) * 2)
                .setAudioPlaybackCaptureConfig(cfg)
                .build();
    }

    /** 폰 소리를 계속 받아서, 지금 열려 있는 음성 인식 통로(pipe)에 흘려 넣는다 */
    private void startPlaybackCapture() {
        stopPlaybackCapture();
        try {
            pbRec = createPlaybackRecord();
            pbRec.startRecording();
        } catch (Exception e) {
            setStatus("폰 소리를 받지 못했어요: " + shorten(e.getMessage()));
            return;
        }
        pbRunning = true;
        final android.media.AudioRecord rec = pbRec;
        pbThread = new Thread(() -> {
            byte[] b = new byte[SR / 10 * 2];   // 0.1초
            while (pbRunning) {
                int r = rec.read(b, 0, b.length);
                if (r <= 0) continue;
                double sum = 0;
                for (int i = 0; i + 1 < r; i += 2) {
                    short v = (short) ((b[i] & 0xff) | (b[i + 1] << 8));
                    sum += (double) v * v;
                }
                float rms = (float) Math.sqrt(sum / Math.max(1, r / 2));
                long now = System.currentTimeMillis();
                if (now - lastLevelUi > 150) {
                    lastLevelUi = now;
                    final int k = Math.max(0, Math.min(20, (int) (rms / 150)));
                    ui.post(() -> {
                        StringBuilder sb = new StringBuilder("입력 ");
                        for (int j = 0; j < k; j++) sb.append('▮');
                        levelView.setText(sb);
                    });
                }
                java.io.OutputStream o = pbOut;
                if (o != null) {
                    try { o.write(b, 0, r); } catch (Exception e) { if (pbOut == o) pbOut = null; }
                }
            }
            try { rec.stop(); } catch (Exception ignored) { }
            rec.release();
        }, "playback-capture");
        pbThread.start();
    }

    private void stopPlaybackCapture() {
        pbRunning = false;
        pbThread = null;
        pbRec = null;
        closePipe();
    }

    private void closePipe() {
        java.io.OutputStream o = pbOut;
        pbOut = null;
        if (o != null) try { o.close(); } catch (Exception ignored) { }
        if (pbReadSide != null) try { pbReadSide.close(); } catch (Exception ignored) { }
        pbReadSide = null;
    }

    /** 음성 인식 한 회차: 새 통로를 만들어 폰 소리를 넣어 주고, 끊지 않고 계속 듣게 한다 */
    private void startPlaybackSession() {
        if (!listening || Build.VERSION.SDK_INT < 33) return;
        try {
            closePipe();
            android.os.ParcelFileDescriptor[] pipe = android.os.ParcelFileDescriptor.createPipe();
            pbReadSide = pipe[0];
            pbOut = new android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]);

            if (recognizer == null) {
                recognizer = (useOnDevice && SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
                        ? SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                        : SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(listener);
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, srcTag());
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0]);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT);
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SR);
            i.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE);
            pbSessionStart = System.currentTimeMillis();
            recognizer.startListening(i);
        } catch (Exception e) {
            handlePlaybackError(SpeechRecognizer.ERROR_CLIENT);
        }
    }

    /** 폰 음성 인식이 폰 소리를 못 받으면: 기기 내 인식으로 바꿔 보고, 그래도 안 되면 Gemini 듣기로 */
    private boolean handlePlaybackError(int error) {
        boolean quick = System.currentTimeMillis() - pbSessionStart < 3000;
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            if (!partial.isEmpty()) { pending = join(pending, partial); partial = ""; updateLive(false); }
            scheduleFlush();
            restart(100, false);
            return true;
        }
        if (quick) pbQuickFails++;
        if (pbQuickFails >= 2 && !useOnDevice && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            useOnDevice = true;
            pbQuickFails = 0;
            setStatus("기본 음성 인식이 폰 소리를 못 받아서, 기기 안 음성 인식으로 바꿔 볼게요");
            restart(300, true);
            return true;
        }
        if (pbQuickFails >= 2) {
            if (!prefs.getString("key", "").trim().isEmpty()) {
                setStatus("이 폰의 음성 인식은 폰 소리를 직접 받지 못해요 → Gemini 듣기로 바꿨어요");
                if (recognizer != null) { try { recognizer.destroy(); } catch (Exception ignored) { } recognizer = null; }
                stopPlaybackCapture();
                startAudio();
            } else {
                stopAll();
                setStatus("이 폰의 음성 인식은 폰 소리를 직접 받지 못해요. Gemini 키를 넣으면 Gemini 듣기로 쓸 수 있어요.");
            }
            return true;
        }
        if (error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE || error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED) {
            return false;   // 기존 안내 문구 사용
        }
        restart(400, true);
        return true;
    }

    private static byte[] toBytes(short[] s) {
        byte[] b = new byte[s.length * 2];
        for (int i = 0; i < s.length; i++) {
            b[2 * i] = (byte) (s[i] & 0xff);
            b[2 * i + 1] = (byte) ((s[i] >> 8) & 0xff);
        }
        return b;
    }

    private static byte[] wav(byte[] pcm) {
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes()).putInt(36 + pcm.length).put("WAVE".getBytes())
         .put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
         .putInt(SR).putInt(SR * 2).putShort((short) 2).putShort((short) 16)
         .put("data".getBytes()).putInt(pcm.length);
        byte[] out = new byte[44 + pcm.length];
        System.arraycopy(h.array(), 0, out, 0, 44);
        System.arraycopy(pcm, 0, out, 44, pcm.length);
        return out;
    }

    private void showAudioStatus() {
        if (System.currentTimeMillis() - lastFailAt < 8000) return;
        setStatus("Gemini 듣기 · 보냄 " + segSent + " / 완료 " + segDone
                + (segFail > 0 ? " / 실패 " + segFail : "")
                + " · 소리 " + (int) dbgRms + " (기준 " + (int) Math.max(dbgFloor * 1.8f, 150f) + ")");
    }

    private void emitSegment(byte[] pcm) {
        ui.post(() -> commitAudio(pcm));
    }

    /** 소리 덩어리 하나를 자막 자리로 만들고, Gemini 결과(원문+번역)로 바꿔 끼운다 */
    private void commitAudio(byte[] pcm) {
        segSent++;
        showAudioStatus();
        final Object marker = new Object();
        int ph = transcript.length();
        appendStyled("🎙 받아 적는 중…\n\n", Color.GRAY, textSize - 6, false);
        transcript.setSpan(marker, ph, transcript.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        render();

        final String key = prefs.getString("key", "").trim();
        final String model = prefs.getString("model", DEFAULT_MODEL).trim();
        final String srcName = LANGS[srcSpin.getSelectedItemPosition()][0];
        final String tgtName = LANGS[tgtSpin.getSelectedItemPosition()][0];
        final ArrayList<String[]> ctx = new ArrayList<>(context);
        final String b64 = android.util.Base64.encodeToString(wav(pcm), android.util.Base64.NO_WRAP);

        audioNet.execute(() -> {
            String[] r = null;
            String err = null;
            try {
                r = withFallback(model, m -> callGeminiAudio(key, m, srcName, tgtName, ctx, b64));
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String[] fr = r;
            final String fe = err;
            ui.post(() -> {
                int a = transcript.getSpanStart(marker), b = transcript.getSpanEnd(marker);
                if (a < 0 || b <= a) { render(); return; }
                transcript.removeSpan(marker);
                SpannableStringBuilder piece = new SpannableStringBuilder();
                showAudioStatus();
                if (fr == null) segFail++; else segDone++;
                if (fr == null) {
                    lastFailAt = System.currentTimeMillis();
                    setStatus("Gemini 받아 적기 실패: " + shorten(fe));
                    piece.append(styled("(이 부분은 받아 적지 못했어요)\n\n", Color.DKGRAY, textSize - 6, false));
                } else if (fr[0].isEmpty() && fr[1].isEmpty()) {
                    // 말소리가 아니었음 – 자리만 지움
                } else {
                    piece.append(styled(fr[0] + "\n", Color.GRAY, textSize - 6, false));
                    piece.append(styled(fr[1] + "\n\n", Color.WHITE, textSize, true));
                    context.add(new String[]{fr[0], fr[1]});
                    while (context.size() > 6) context.removeFirst();
                }
                transcript.replace(a, b, piece);
                render();
            });
        });
    }

    private interface ModelCall<T> { T run(String model) throws Exception; }

    /** 붐비거나 시간 초과면 같은 모델 한 번 더, 그다음 예비 모델로 */
    private <T> T withFallback(String model, ModelCall<T> call) throws Exception {
        ArrayList<String> models = new ArrayList<>();
        models.add(model);
        for (String m : BACKUP_MODELS) if (!models.contains(m)) models.add(m);
        Exception last = null;
        for (int i = 0; i < models.size(); i++) {
            for (int attempt = 0; attempt < (i == 0 ? 2 : 1); attempt++) {
                try {
                    return call.run(models.get(i));
                } catch (Exception e) {
                    last = e;
                    String msg = String.valueOf(e.getMessage());
                    boolean busy = msg.startsWith("HTTP 503") || msg.startsWith("HTTP 429")
                            || msg.startsWith("HTTP 500") || msg.startsWith("HTTP 404")
                            || e instanceof java.net.SocketTimeoutException
                            || msg.toLowerCase().contains("timeout");
                    if (!busy) throw e;
                    Thread.sleep(600);
                }
            }
        }
        throw last;
    }

    private String[] callGeminiAudio(String key, String model, String srcName, String tgtName,
                                     ArrayList<String[]> ctx, String wavB64) throws Exception {
        StringBuilder p = new StringBuilder();
        p.append("이 오디오는 회의에서 ").append(srcName).append("로 말하는 소리입니다. ")
         .append(playbackMode() ? "폰에서 재생되는 영상 소리를 직접 녹음한 것이라 배경 음악이나 효과음이 섞여 있을 수 있습니다.\n"
                 : "헤드셋 소리를 이어폰 마이크로 다시 녹음해서 음질이 낮고 웅웅거릴 수 있습니다.\n")
         .append("1) 들리는 말을 ").append(srcName).append(" 원문 그대로 정확하게 받아 적으세요. ")
         .append("앞 문맥과 회의 흐름을 참고해 잘 안 들리는 단어를 가장 그럴듯하게 판단하세요.\n")
         .append("2) 그 내용을 자연스러운 ").append(tgtName).append("로 번역하세요.\n")
         .append("말소리가 없거나 전혀 알아들을 수 없으면 둘 다 빈 문자열로 두세요.\n")
         .append("반드시 JSON 한 개만 출력: {\"source\": \"원문\", \"translation\": \"번역\"}\n");
        if (!ctx.isEmpty()) {
            p.append("\n[앞 문맥]\n");
            for (String[] c : ctx) p.append(c[0]).append("\n→ ").append(c[1]).append("\n");
        }
        JSONArray parts = new JSONArray()
                .put(new JSONObject().put("text", p.toString()))
                .put(new JSONObject().put("inline_data",
                        new JSONObject().put("mime_type", "audio/wav").put("data", wavB64)));
        JSONObject body = new JSONObject();
        body.put("contents", new JSONArray().put(new JSONObject().put("role", "user").put("parts", parts)));
        body.put("generationConfig", new JSONObject()
                .put("temperature", 0.2)
                .put("responseMimeType", "application/json"));

        String text = postGenerate(key, model, body, 15000);
        text = text.trim();
        if (text.startsWith("```")) {
            text = text.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("```\\s*$", "").trim();
        }
        JSONObject j = new JSONObject(text);
        return new String[]{j.optString("source", "").trim(), j.optString("translation", "").trim()};
    }

    /** 답하기 전에 '생각'하는 단계를 끄면 훨씬 빨라짐. 모델이 그 설정을 거부하면 빼고 다시 보냄 */
    private String postGenerate(String key, String model, JSONObject body, int readTimeout) throws Exception {
        JSONObject fast = new JSONObject(body.toString());
        JSONObject gc = fast.optJSONObject("generationConfig");
        if (gc == null) { gc = new JSONObject(); fast.put("generationConfig", gc); }
        if (model.contains("2.5")) gc.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
        else gc.put("thinkingConfig", new JSONObject().put("thinkingLevel", "minimal"));
        try {
            return postGenerateRaw(key, model, fast, readTimeout);
        } catch (Exception e) {
            if (String.valueOf(e.getMessage()).startsWith("HTTP 400")) {
                return postGenerateRaw(key, model, body, readTimeout);
            }
            throw e;
        }
    }

    private String postGenerateRaw(String key, String model, JSONObject body, int readTimeout) throws Exception {
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(readTimeout);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("x-goog-api-key", key);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        String resp = readAll(code < 300 ? c.getInputStream() : c.getErrorStream());
        c.disconnect();
        if (code >= 300) {
            String msg = "HTTP " + code;
            try { msg += " " + new JSONObject(resp).getJSONObject("error").getString("message"); } catch (Exception ignored) { }
            throw new Exception(msg);
        }
        JSONArray parts = new JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (part.optBoolean("thought", false)) continue;
            out.append(part.optString("text", ""));
        }
        return out.toString();
    }

    // ───────── 끊긴 말 이어 붙이기 ─────────

    private int gapMs() { return prefs.getInt("gap", 2500); }

    private String join(String a, String b) {
        if (a == null || a.isEmpty()) return b == null ? "" : b;
        if (b == null || b.isEmpty()) return a;
        String c = srcCode();
        boolean noSpace = c.equals("ja") || c.equals("zh") || c.equals("th");
        return noSpace ? a + b : a + " " + b;
    }

    /** 화면 아래쪽 '말하는 중' 미리보기 갱신 (모인 문단 + 지금 조각) */
    private void updateLive(boolean preview) {
        liveSrc = join(pending, partial);
        if (liveSrc.isEmpty()) liveTr = "";
        render();
        if (!preview || liveSrc.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (!partialBusy && now - lastPartialTr > 800) {
            partialBusy = true;
            lastPartialTr = now;
            final String asked = liveSrc;
            translate(asked, out -> {
                partialBusy = false;
                if (out != null && liveSrc.startsWith(asked.substring(0, Math.min(asked.length(), 5)))) {
                    liveTr = out;
                    render();
                }
            });
        }
    }

    private final Runnable flushCheck = this::flush;

    private void scheduleFlush() {
        ui.removeCallbacks(flushCheck);
        ui.postDelayed(flushCheck, 300);
    }

    /** 말이 충분히 멈췄으면(또는 문단이 너무 길면) 모인 문단을 한꺼번에 번역 */
    private static final int MIN_SENTENCE = 30;   // 이보다 짧은 문장은 다음 문장과 붙여서 번역
    private static final int SMART_LEN = 160;     // 문장 부호 없이 이만큼 쌓이면 Gemini에게 문장 단위로 나눠 달라고 함
    private boolean smartBusy = false;

    /**
     * 모인 말을 문장 단위로 끊어서 번역:
     * 1) 말이 충분히 멈추면 전부
     * 2) 문장 부호(. ? !)가 있으면 마지막 완성 문장까지
     * 3) 문장 부호 없이 길어지면 Gemini가 완성된 문장까지만 번역하고 끝나지 않은 부분은 다음으로 넘김
     */
    private void flush() {
        if (pending.isEmpty()) return;
        long quiet = System.currentTimeMillis() - lastHeard;

        if (partial.isEmpty() && quiet >= gapMs() && !smartBusy) {
            String para = pending;
            pending = "";
            liveTr = "";
            commit(para);
            updateLive(false);
            return;
        }

        int cut = lastSentenceEnd(pending);
        if (cut >= MIN_SENTENCE) {
            String done = pending.substring(0, cut).trim();
            pending = pending.substring(cut).trim();
            liveTr = "";
            commit(done);
            updateLive(false);
        } else if (pending.length() >= SMART_LEN && !smartBusy) {
            if (geminiOn() && !srcCode().equals(tgtCode())) {
                String para = pending;
                pending = "";
                commitSmart(para);
                updateLive(false);
            } else if (pending.length() >= MAX_PARAGRAPH / 2) {
                int sp = pending.lastIndexOf(' ', MAX_PARAGRAPH / 2);
                if (sp < MIN_SENTENCE) sp = Math.min(pending.length(), MAX_PARAGRAPH / 2);
                String done = pending.substring(0, sp).trim();
                pending = pending.substring(sp).trim();
                commit(done);
                updateLive(false);
            }
        }
        if (!pending.isEmpty()) {
            ui.removeCallbacks(flushCheck);
            ui.postDelayed(flushCheck, 300);
        }
    }

    /** 마지막 '완성된 문장'이 끝나는 위치 (문장 부호 바로 뒤). 없으면 -1 */
    private static int lastSentenceEnd(String t) {
        for (int i = t.length() - 1; i >= 0; i--) {
            char c = t.charAt(i);
            if (c == '.' || c == '?' || c == '!' || c == '。' || c == '？' || c == '！') {
                boolean endOk = i == t.length() - 1 || Character.isWhitespace(t.charAt(i + 1))
                        || c == '。' || c == '？' || c == '！';
                // 숫자 사이 점(3.5)이나 짧은 약어(Mr.)는 문장 끝으로 보지 않음
                boolean decimal = c == '.' && i > 0 && i + 1 < t.length()
                        && Character.isDigit(t.charAt(i - 1)) && Character.isDigit(t.charAt(i + 1));
                boolean abbr = c == '.' && i >= 2 && t.substring(Math.max(0, i - 3), i).matches(".*\\b(Mr|Ms|Dr|vs|St|Mrs)$");
                if (endOk && !decimal && !abbr) return i + 1;
            }
        }
        return -1;
    }

    /** Gemini가 완성된 문장만 골라 원문/번역을 주고, 끝나지 않은 꼬리는 돌려줌 */
    private void commitSmart(final String para) {
        smartBusy = true;
        final Object marker = new Object();
        int ph = transcript.length();
        appendStyled("…\n\n", Color.WHITE, textSize, true);
        transcript.setSpan(marker, ph, transcript.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        render();

        final String key = prefs.getString("key", "").trim();
        final String model = prefs.getString("model", DEFAULT_MODEL).trim();
        final String srcName = LANGS[srcSpin.getSelectedItemPosition()][0];
        final String tgtName = LANGS[tgtSpin.getSelectedItemPosition()][0];
        final ArrayList<String[]> ctx = new ArrayList<>(context);
        net.execute(() -> {
            String[] r = null;
            try {
                r = withFallback(model, m -> callGeminiSplit(key, m, srcName, tgtName, ctx, para));
            } catch (Exception ignored) { }
            final String[] fr = r;
            ui.post(() -> {
                smartBusy = false;
                int a = transcript.getSpanStart(marker), b = transcript.getSpanEnd(marker);
                if (fr == null) {
                    // 실패: 통째로 일반 번역으로
                    if (a >= 0 && b > a) { transcript.removeSpan(marker); transcript.replace(a, b, ""); }
                    commit(para);
                    return;
                }
                String done = fr[0], tr = fr[1], rest = fr[2];
                if (a >= 0 && b > a) {
                    transcript.removeSpan(marker);
                    SpannableStringBuilder piece = new SpannableStringBuilder();
                    if (!done.isEmpty()) {
                        piece.append(styled(done + "\n", Color.GRAY, textSize - 6, false));
                        piece.append(styled(tr + "\n\n", Color.WHITE, textSize, true));
                        context.add(new String[]{done, tr});
                        while (context.size() > 6) context.removeFirst();
                    }
                    transcript.replace(a, b, piece);
                }
                if (!rest.isEmpty()) pending = join(rest, pending);   // 끝나지 않은 부분은 다음 문장과 이어서
                updateLive(false);
                scheduleFlush();
            });
        });
    }

    private String[] callGeminiSplit(String key, String model, String srcName, String tgtName,
                                     ArrayList<String[]> ctx, String text) throws Exception {
        StringBuilder p = new StringBuilder();
        p.append("당신은 실시간 통역사입니다. 아래는 음성 인식으로 받아 적은 ").append(srcName)
         .append(" 말인데, 문장 부호가 없고 마지막 문장은 아직 말하는 중이라 끝나지 않았을 수 있습니다.\n")
         .append("1) 앞에서부터 '완성된 문장들'만 골라 문장 부호를 넣어 정리하고 (source)\n")
         .append("2) 그 부분을 자연스러운 ").append(tgtName).append("로 번역하고 (translation)\n")
         .append("3) 아직 끝나지 않은 마지막 부분은 원문 그대로 rest에 넣으세요. 모두 완성됐다면 rest는 빈 문자열.\n")
         .append("음성 인식 오류는 문맥으로 바로잡으세요. 반드시 JSON 한 개만 출력: ")
         .append("{\"source\": \"\", \"translation\": \"\", \"rest\": \"\"}\n");
        if (!ctx.isEmpty()) {
            p.append("\n[앞 문맥]\n");
            for (String[] c : ctx) p.append(c[0]).append("\n→ ").append(c[1]).append("\n");
        }
        p.append("\n[받아 적은 말]\n").append(text);
        JSONObject body = new JSONObject();
        body.put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", p.toString())))));
        body.put("generationConfig", new JSONObject().put("temperature", 0.2)
                .put("responseMimeType", "application/json"));
        String out = postGenerate(key, model, body, 10000).trim();
        if (out.startsWith("```")) out = out.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("```\\s*$", "").trim();
        JSONObject j = new JSONObject(out);
        String src = j.optString("source", "").trim();
        String tr = j.optString("translation", "").trim();
        String rest = j.optString("rest", "").trim();
        if (src.isEmpty() && rest.isEmpty()) throw new Exception("빈 응답");
        return new String[]{src, tr, rest};
    }

    private static String first(Bundle r) {
        ArrayList<String> list = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return (list == null || list.isEmpty()) ? null : list.get(0);
    }

    // ───────── 자막 표시 ─────────

    /** 끝난 문장 하나를 자막에 추가 (원문은 작게 회색, 번역은 크게) */
    private void commit(final String src) {
        appendStyled(src + "\n", Color.GRAY, textSize - 6, false);
        // 번역이 도착하면 바꿔 끼울 자리 (표시용 객체로 위치를 추적)
        final Object marker = new Object();
        int ph = transcript.length();
        appendStyled("…\n\n", Color.WHITE, textSize, true);
        transcript.setSpan(marker, ph, transcript.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        translateFinal(src, (out, tag) -> {
            String t = out == null ? (modelReady ? "(번역 실패)" : "(번역 준비 중)") : out;
            int a = transcript.getSpanStart(marker), b = transcript.getSpanEnd(marker);
            if (a >= 0 && b > a) {
                transcript.removeSpan(marker);
                SpannableStringBuilder piece = styled(t + "\n", Color.WHITE, textSize, true);
                if (!tag.isEmpty()) piece.append(styled(tag + "\n", Color.DKGRAY, textSize - 10, false));
                piece.append("\n");
                transcript.replace(a, b, piece);
            }
            render();
        });
    }

    // ───────── Gemini 번역 ─────────

    private interface Done2 { void on(String s, String tag); }

    private boolean geminiOn() {
        return prefs.getBoolean("gemini", false) && !prefs.getString("key", "").trim().isEmpty();
    }

    /** 끝난 문장 번역: Gemini가 켜져 있으면 Gemini, 실패하거나 꺼져 있으면 폰 내장 번역 */
    private void translateFinal(String src, Done2 done) {
        if (!geminiOn() || srcCode().equals(tgtCode())) {
            translate(src, out -> done.on(out, ""));
            return;
        }
        final String key = prefs.getString("key", "").trim();
        final String model = prefs.getString("model", DEFAULT_MODEL).trim();
        final String srcName = LANGS[srcSpin.getSelectedItemPosition()][0];
        final String tgtName = LANGS[tgtSpin.getSelectedItemPosition()][0];
        final ArrayList<String[]> ctx = new ArrayList<>(context);
        net.execute(() -> {
            String out = null;
            try {
                out = callGeminiRetry(key, model, srcName, tgtName, ctx, src);
            } catch (Exception e) {
                lastGeminiError = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String result = out;
            ui.post(() -> {
                if (result != null) {
                    context.add(new String[]{src, result});
                    while (context.size() > 6) context.removeFirst();
                    done.on(result, "");
                } else {
                    lastFailAt = System.currentTimeMillis();
                    setStatus("Gemini 번역 실패: " + shorten(lastGeminiError) + " → 폰 내장 번역으로 대신했어요");
                    translate(src, o -> done.on(o, "(내장 번역)"));
                }
            });
        });
    }

    private static final String DEFAULT_MODEL = "gemini-flash-lite-latest";
    private static final String OLD_DEFAULT = "gemini-flash-latest";
    private static final String FLASH_MODEL = "gemini-flash-latest";

    private static final String[] BACKUP_MODELS = {"gemini-2.5-flash-lite", "gemini-flash-latest"};

    /** 서버가 붐비면(503/429/500) 잠깐 뒤 다시, 그래도 안 되면 예비 모델로 시도 */
    private String callGeminiRetry(String key, String model, String srcName, String tgtName,
                                   ArrayList<String[]> ctx, String text) throws Exception {
        ArrayList<String> models = new ArrayList<>();
        models.add(model);
        for (String m : BACKUP_MODELS) if (!models.contains(m)) models.add(m);
        Exception last = null;
        for (int i = 0; i < models.size(); i++) {
            try {
                return callGemini(key, models.get(i), srcName, tgtName, ctx, text);
            } catch (Exception e) {
                last = e;
                String msg = String.valueOf(e.getMessage());
                boolean busy = msg.startsWith("HTTP 503") || msg.startsWith("HTTP 429")
                        || msg.startsWith("HTTP 500") || msg.startsWith("HTTP 404")
                        || e instanceof java.net.SocketTimeoutException
                        || msg.toLowerCase().contains("timeout");
                if (!busy) throw e;          // 키 오류 등은 바로 알림
                if (i == 0) {                // 첫 모델은 한 번 더 기다렸다 시도
                    Thread.sleep(700);
                    try { return callGemini(key, models.get(i), srcName, tgtName, ctx, text); }
                    catch (Exception e2) { last = e2; }
                }
            }
        }
        throw last;
    }

    private String callGemini(String key, String model, String srcName, String tgtName,
                              ArrayList<String[]> ctx, String text) throws Exception {
        StringBuilder p = new StringBuilder();
        p.append("당신은 회의 실시간 통역사입니다. 음성 인식으로 받아 적은 ").append(srcName)
         .append(" 문장을 자연스러운 ").append(tgtName).append("로 번역하세요.\n")
         .append("- 음성 인식 오류가 있을 수 있으니, 앞 문맥을 보고 명백한 오인식은 바로잡아 번역하세요.\n")
         .append("- 말이 중간에 끊겨 문장 부호가 없거나 어색하게 이어져 있을 수 있으니, 의미가 자연스럽게 이어지도록 문장을 다듬어 번역하세요.\n")
         .append("- 설명, 따옴표, 원문 없이 '새 문장'의 번역만 출력하세요.\n\n");
        if (!ctx.isEmpty()) {
            p.append("[앞 문맥]\n");
            for (String[] c : ctx) p.append(c[0]).append("\n→ ").append(c[1]).append("\n");
            p.append("\n");
        }
        p.append("[새 문장]\n").append(text);

        JSONObject body = new JSONObject();
        JSONArray contents = new JSONArray();
        JSONObject user = new JSONObject();
        user.put("role", "user");
        user.put("parts", new JSONArray().put(new JSONObject().put("text", p.toString())));
        contents.put(user);
        body.put("contents", contents);
        body.put("generationConfig", new JSONObject().put("temperature", 0.2));

        String r = postGenerate(key, model, body, 10000).trim();
        if (r.isEmpty()) throw new Exception("빈 응답");
        return r;
    }

    /** API 키로 쓸 수 있는 Gemini 텍스트 모델 목록: {이름, 표시 이름} */
    private ArrayList<String[]> listModels(String key) throws Exception {
        ArrayList<String[]> out = new ArrayList<>();
        String pageToken = "";
        for (int page = 0; page < 5; page++) {
            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200"
                    + (pageToken.isEmpty() ? "" : "&pageToken=" + pageToken));
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setRequestProperty("x-goog-api-key", key);
            int code = c.getResponseCode();
            String resp = readAll(code < 300 ? c.getInputStream() : c.getErrorStream());
            c.disconnect();
            if (code >= 300) throw new Exception("HTTP " + code);
            JSONObject j = new JSONObject(resp);
            JSONArray arr = j.optJSONArray("models");
            if (arr != null) for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.getJSONObject(i);
                String name = m.optString("name").replace("models/", "");
                if (!name.startsWith("gemini")) continue;
                String low = name.toLowerCase();
                if (low.contains("image") || low.contains("tts") || low.contains("audio")
                        || low.contains("embedding") || low.contains("live")) continue;
                JSONArray meth = m.optJSONArray("supportedGenerationMethods");
                boolean gen = false;
                if (meth != null) for (int k = 0; k < meth.length(); k++)
                    if ("generateContent".equals(meth.optString(k))) gen = true;
                if (!gen) continue;
                out.add(new String[]{name, m.optString("displayName", name)});
            }
            pageToken = j.optString("nextPageToken", "");
            if (pageToken.isEmpty()) break;
        }
        // Flash 계열을 위로
        out.sort((a, b) -> {
            int fa = a[0].contains("flash") ? 0 : 1, fb = b[0].contains("flash") ? 0 : 1;
            if (fa != fb) return fa - fb;
            return b[0].compareTo(a[0]);
        });
        return out;
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int n;
        while ((n = is.read(b)) > 0) bo.write(b, 0, n);
        return bo.toString("UTF-8");
    }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }

    private void updateSettingsLabel() {
        settingsBtn.setText(playbackMode() ? "⚙ 폰 소리" : audioModeOn() ? "⚙ Gemini 듣기" : geminiOn() ? "⚙ Gemini" : "⚙ 내장");
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, 0);

        RadioGroup rg = new RadioGroup(this);
        RadioButton rLocal = new RadioButton(this);
        rLocal.setText("폰 내장 번역 (무료, 인터넷 불필요)");
        rLocal.setId(1);
        RadioButton rGem = new RadioButton(this);
        rGem.setText("Gemini 번역 (더 자연스러움, 인터넷 필요)");
        rGem.setId(2);
        rg.addView(rLocal);
        rg.addView(rGem);
        rg.check(prefs.getBoolean("gemini", false) ? 2 : 1);
        box.addView(rg);

        TextView aLabel = new TextView(this);
        aLabel.setText("\n받아 적기 방식");
        box.addView(aLabel);
        RadioGroup aRg = new RadioGroup(this);
        RadioButton aPhone = new RadioButton(this);
        aPhone.setText("폰 음성 인식 – 빠름, 가끔 잘못 받아 적음");
        aPhone.setId(301);
        RadioButton aGem = new RadioButton(this);
        aGem.setText("Gemini가 직접 듣기 – 더 정확, 몇 초 늦게 나옴 (Gemini 키 필요)");
        aGem.setId(302);
        aRg.addView(aPhone);
        aRg.addView(aGem);
        aRg.check(prefs.getBoolean("audioMode", false) ? 302 : 301);
        box.addView(aRg);

        TextView sLabel = new TextView(this);
        sLabel.setText("\n소리 받는 곳");
        box.addView(sLabel);
        RadioGroup sRg = new RadioGroup(this);
        String[][] srcOpts = {{"bt", "블루투스 이어폰 마이크 (회의 헤드셋 소리)"},
                {"phone", "폰 마이크"},
                {"playback", "폰에서 나오는 소리 (유튜브 등)"}};
        for (int si = 0; si < srcOpts.length; si++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(srcOpts[si][1]);
            rb.setId(400 + si);
            sRg.addView(rb);
            if (srcOpts[si][0].equals(srcMode())) sRg.check(400 + si);
        }
        box.addView(sRg);

        TextView gLabel = new TextView(this);
        gLabel.setText("\n말이 잠깐 끊겨도 한 문단으로 이어 붙이는 시간");
        box.addView(gLabel);
        RadioGroup gapRg = new RadioGroup(this);
        int[] gaps = {1500, 2500, 4000};
        String[] gapNames = {"1.5초 (빨리 번역, 더 자주 끊김)", "2.5초 (보통)", "4초 (문장이 덜 끊김, 조금 늦게 번역)"};
        for (int gi = 0; gi < gaps.length; gi++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(gapNames[gi]);
            rb.setId(100 + gi);
            gapRg.addView(rb);
            if (gaps[gi] == prefs.getInt("gap", 2500)) gapRg.check(100 + gi);
        }
        box.addView(gapRg);

        TextView kLabel = new TextView(this);
        kLabel.setText("\nGemini API 키 (aistudio.google.com 에서 발급)");
        box.addView(kLabel);
        EditText keyEt = new EditText(this);
        keyEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyEt.setHint("AI Studio에서 복사한 키 붙여넣기 (AQ.… 또는 AIza…)");
        keyEt.setText(prefs.getString("key", ""));
        box.addView(keyEt);

        TextView qLabel = new TextView(this);
        qLabel.setText("\nGemini 모델 선택");
        box.addView(qLabel);
        RadioGroup qRg = new RadioGroup(this);
        RadioButton qLite = new RadioButton(this);
        qLite.setText("빠름 (Flash-Lite) – 빨리 나오고 덜 붐빔");
        qLite.setId(201);
        RadioButton qFlash = new RadioButton(this);
        qFlash.setText("더 좋은 번역 (Flash) – 조금 느리고 붐빌 때가 있음");
        qFlash.setId(202);
        RadioButton qOther = new RadioButton(this);
        qOther.setText("직접 고르기 (아래 목록에서)");
        qOther.setId(203);
        qRg.addView(qLite);
        qRg.addView(qFlash);
        qRg.addView(qOther);
        box.addView(qRg);

        TextView mLabel = new TextView(this);
        mLabel.setText("\n지금 쓸 모델 이름");
        box.addView(mLabel);
        EditText modelEt = new EditText(this);
        modelEt.setInputType(InputType.TYPE_CLASS_TEXT);
        modelEt.setText(prefs.getString("model", DEFAULT_MODEL));
        box.addView(modelEt);

        Button listBtn = new Button(this);
        listBtn.setText("내 키로 쓸 수 있는 모델 목록 불러오기");
        listBtn.setAllCaps(false);
        listBtn.setOnClickListener(v -> {
            String k = keyEt.getText().toString().trim();
            if (k.isEmpty()) k = prefs.getString("key", "");
            if (k.isEmpty()) { listBtn.setText("먼저 API 키를 넣어 주세요"); return; }
            listBtn.setText("불러오는 중…");
            final String key = k;
            net.execute(() -> {
                ArrayList<String[]> models = new ArrayList<>();
                String err = null;
                try { models = listModels(key); } catch (Exception e) { err = e.getMessage(); }
                final ArrayList<String[]> fm = models;
                final String fe = err;
                ui.post(() -> {
                    listBtn.setText("내 키로 쓸 수 있는 모델 목록 불러오기");
                    if (fe != null || fm.isEmpty()) {
                        listBtn.setText("목록을 못 불러왔어요: " + shorten(fe));
                        return;
                    }
                    String[] labels = new String[fm.size()];
                    for (int i = 0; i < fm.size(); i++) labels[i] = fm.get(i)[1] + "\n" + fm.get(i)[0];
                    new AlertDialog.Builder(this)
                            .setTitle("모델 고르기 (Flash 계열 추천)")
                            .setItems(labels, (d2, which) -> {
                                modelEt.setText(fm.get(which)[0]);
                                qRg.check(203);
                            })
                            .show();
                });
            });
        });
        box.addView(listBtn);

        String curModel = prefs.getString("model", DEFAULT_MODEL);
        qRg.check(curModel.equals(DEFAULT_MODEL) ? 201 : curModel.equals(FLASH_MODEL) ? 202 : 203);
        qRg.setOnCheckedChangeListener((g, id) -> {
            if (id == 201) modelEt.setText(DEFAULT_MODEL);
            else if (id == 202) modelEt.setText(FLASH_MODEL);
        });

        TextView note = new TextView(this);
        note.setText("\n키는 이 폰 안에만 저장돼요. 말하는 도중의 미리보기는 폰 내장 번역, 문장이 끝나면 Gemini 번역으로 바뀌어요.");
        note.setTextSize(12);
        box.addView(note);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        new AlertDialog.Builder(this)
                .setTitle("번역 설정")
                .setView(sv)
                .setPositiveButton("저장", (d, w) -> {
                    String m = modelEt.getText().toString().trim();
                    prefs.edit()
                            .putBoolean("gemini", rg.getCheckedRadioButtonId() == 2)
                            .putString("key", keyEt.getText().toString().trim().isEmpty()
                                    ? prefs.getString("key", "") : keyEt.getText().toString().trim())
                            .putString("model", m.isEmpty() ? DEFAULT_MODEL : m)
                            .putString("srcMode", sRg.getCheckedRadioButtonId() >= 400
                                    ? srcOpts[sRg.getCheckedRadioButtonId() - 400][0] : "bt")
                            .putBoolean("btmic", sRg.getCheckedRadioButtonId() == 400)
                            .putBoolean("audioMode", aRg.getCheckedRadioButtonId() == 302)
                            .putInt("gap", gapRg.getCheckedRadioButtonId() >= 100
                                    ? gaps[gapRg.getCheckedRadioButtonId() - 100] : 2500)
                            .apply();
                    btMicBox.setChecked(sRg.getCheckedRadioButtonId() == 400);
                    updateSettingsLabel();
                    if (rg.getCheckedRadioButtonId() == 2) testGemini();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    /** 저장 직후 짧은 문장으로 키가 동작하는지 확인 */
    private void testGemini() {
        if (!geminiOn()) { setStatus("Gemini를 쓰려면 API 키를 넣어 주세요"); return; }
        setStatus("Gemini 연결 확인 중…");
        final String key = prefs.getString("key", "").trim();
        final String model = prefs.getString("model", DEFAULT_MODEL).trim();
        net.execute(() -> {
            String msg;
            try {
                String r = callGeminiRetry(key, model, "영어", "한국어", new ArrayList<>(), "Hello, nice to meet you.");
                msg = "Gemini 연결 성공 ✅ (예: " + shorten(r) + ")";
            } catch (Exception e) {
                String em = String.valueOf(e.getMessage());
                if (em.startsWith("HTTP 503") || em.startsWith("HTTP 429") || em.startsWith("HTTP 500")
                        || em.toLowerCase().contains("timeout"))
                    msg = "Gemini 서버가 지금 붐벼요 (키는 정상). 잠시 뒤 설정에서 다시 저장해 보세요. " + shorten(em);
                else
                    msg = "Gemini 연결 실패 ❌ " + shorten(em) + " – 키와 모델 이름을 확인해 주세요";
            }
            final String fm = msg;
            ui.post(() -> setStatus(fm));
        });
    }

    private void appendStyled(String s, int color, int size, boolean bold) {
        transcript.append(styled(s, color, size, bold));
    }

    private SpannableStringBuilder styled(String s, int color, int size, boolean bold) {
        SpannableStringBuilder sb = new SpannableStringBuilder(s);
        sb.setSpan(new ForegroundColorSpan(color), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new AbsoluteSizeSpan(size, true), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) sb.setSpan(new StyleSpan(Typeface.BOLD), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    private void render() {
        // 오래된 자막이 너무 길어지면 앞부분을 잘라 가볍게 유지
        if (transcript.length() > 20000) transcript.delete(0, transcript.length() - 15000);
        transcriptView.setText(transcript);
        SpannableStringBuilder live = new SpannableStringBuilder();
        if (!liveSrc.isEmpty()) {
            live.append(styled(liveSrc + "\n", Color.rgb(140, 170, 200), textSize - 6, false));
            if (!liveTr.isEmpty()) live.append(styled(liveTr, Color.rgb(170, 220, 255), textSize, true));
        }
        liveView.setText(live);
        if (follow) scrollToEnd();
        else if (jumpBtn != null) jumpBtn.setVisibility(View.VISIBLE);
    }

    private Button smallButton(String text, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextSize(13);
        btn.setAllCaps(false);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setPadding(dp(6), 0, dp(6), 0);
        btn.setOnClickListener(l);
        return btn;
    }

    private void setControlsVisible(boolean show) {
        controls.setVisibility(show ? View.VISIBLE : View.GONE);
        miniBar.setVisibility(show ? View.GONE : View.VISIBLE);
        refreshStartLabels();
    }

    private void refreshStartLabels() {
        startBtn.setText(listening ? "■ 멈춤" : "▶ 시작");
        if (miniStart != null) miniStart.setText(listening ? "■ 멈춤" : "▶ 시작");
    }

    private boolean isAtBottom() {
        View child = scroll.getChildAt(0);
        if (child == null) return true;
        int diff = child.getBottom() - (scroll.getHeight() + scroll.getScrollY());
        return diff <= dp(40);
    }

    private void scrollToEnd() {
        scroll.post(() -> {
            View child = scroll.getChildAt(0);
            if (child == null) return;
            programmaticScroll = true;
            scroll.scrollTo(0, Math.max(0, child.getBottom() - scroll.getHeight()));
            scroll.post(() -> programmaticScroll = false);
        });
    }

    private void saveSize() {
        prefs.edit().putInt("size", textSize).apply();
    }

    private void setStatus(String s) {
        statusView.setText(s);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
