package kr.livetr;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * 실시간 번역 자막 앱 – Gemini Live Translate (구글 번역 앱의 실시간 번역과 같은 계열 모델) 사용.
 * 소리를 계속 흘려보내면 모델이 알아서 받아 적고, 문장을 나누고, 번역한다.
 */
public class MainActivity extends Activity {

    // 화면 이름, 번역 대상 언어 코드 (원래 말하는 언어는 모델이 자동으로 알아냄)
    private static final String[][] LANGS = {
            {"한국어", "ko"}, {"영어", "en"}, {"일본어", "ja"}, {"중국어(간체)", "zh-Hans"},
            {"중국어(번체)", "zh-Hant"}, {"스페인어", "es"}, {"프랑스어", "fr"}, {"독일어", "de"},
            {"베트남어", "vi"}, {"태국어", "th"}, {"인도네시아어", "id"}, {"러시아어", "ru"},
            {"이탈리아어", "it"}, {"포르투갈어(브라질)", "pt-BR"},
    };

    // 입력 언어: 화면 이름, 언어 코드 ("" = 자동 감지)
    private static final String[][] SRC_LANGS = {
            {"자동 감지", ""}, {"영어", "en"}, {"중국어", "zh"}, {"일본어", "ja"}, {"한국어", "ko"},
    };

    // 시도할 연결 방식 (모델 이름, 받아 적기 설정 위치). 앞에서 실패하면 다음 것으로.
    private static final String[][] SETUPS = {
            {"gemini-4-live-translate", "gen"},
            {"gemini-3.5-live-translate-preview", "gen"},
            {"gemini-4-live-translate", "setup"},
            {"gemini-3.5-live-translate-preview", "setup"},
    };

    private static final int SR = 16000;
    private static final String WS_URL =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private AudioManager am;

    // 화면
    private Spinner tgtSpin, srcSpin;
    private boolean hintsOff = false;   // 서버가 입력 언어 힌트를 거부하면 빼고 연결
    private Button startBtn, settingsBtn, miniStart, jumpBtn;
    private LinearLayout controls, miniBar;
    private TextView statusView, levelView, transcriptView, liveView;
    private ScrollView scroll;
    private int textSize = 22;
    private boolean follow = true, programmaticScroll = false;
    private boolean touching = false;
    private long lastTouch = 0;
    private static final long RESUME_MS = 15000;   // 위로 올려 읽다가 15초 동안 손대지 않으면 다시 최신으로

    // 자막
    private final SpannableStringBuilder transcript = new SpannableStringBuilder();
    private final StringBuilder curSrc = new StringBuilder();
    private final StringBuilder curTr = new StringBuilder();
    private final StringBuilder log = new StringBuilder();   // 저장용 전체 기록 (화면에서 잘려도 유지)
    private long lastText = 0;

    // 연결
    private final OkHttpClient http = new OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build();
    private volatile WebSocket ws;
    private volatile boolean wsReady = false;
    private boolean everReady = false;
    private int setupIndex = 0;
    private int sessionNo = 0;
    private String lastError = "";

    // 소리
    private volatile boolean listening = false;
    private volatile boolean audioRunning = false;
    private Thread audioThread;
    private long lastLevelUi = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        textSize = prefs.getInt("size", textSize);
        setupIndex = prefs.getInt("setupIndex", 0);
        if (setupIndex >= SETUPS.length) setupIndex = 0;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(8), dp(4), dp(8), dp(4));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);

        // 1줄: 번역할 언어 + 설정
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        String[] srcNames = new String[SRC_LANGS.length];
        for (int i = 0; i < SRC_LANGS.length; i++) srcNames[i] = SRC_LANGS[i][0];
        srcSpin = new Spinner(this);
        srcSpin.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, srcNames));
        srcSpin.setSelection(Math.min(prefs.getInt("src", 0), SRC_LANGS.length - 1));
        srcSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos != prefs.getInt("src", 0)) {
                    prefs.edit().putInt("src", pos).apply();
                    if (listening) { stopAll(); setStatus("입력 언어가 바뀌어서 멈췄어요. 다시 시작을 눌러 주세요."); }
                }
            }
            public void onNothingSelected(AdapterView<?> p) { }
        });
        TextView lbl = new TextView(this);
        lbl.setText(" → ");
        lbl.setTextSize(16);
        String[] names = new String[LANGS.length];
        for (int i = 0; i < LANGS.length; i++) names[i] = LANGS[i][0];
        tgtSpin = new Spinner(this);
        tgtSpin.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        tgtSpin.setSelection(Math.min(prefs.getInt("tgt", 0), LANGS.length - 1));
        tgtSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos != prefs.getInt("tgt", 0)) {
                    prefs.edit().putInt("tgt", pos).apply();
                    if (listening) { stopAll(); setStatus("번역 언어가 바뀌어서 멈췄어요. 다시 시작을 눌러 주세요."); }
                }
            }
            public void onNothingSelected(AdapterView<?> p) { }
        });
        settingsBtn = smallButton("⚙", v -> showSettings());
        row1.addView(srcSpin, new LinearLayout.LayoutParams(0, dp(40), 1));
        row1.addView(lbl);
        row1.addView(tgtSpin, new LinearLayout.LayoutParams(0, dp(40), 1));
        row1.addView(settingsBtn, new LinearLayout.LayoutParams(-2, dp(40)));
        controls.addView(row1);

        // 2줄: 시작 + 작은 버튼들
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        startBtn = smallButton("▶ 시작", v -> { if (listening) stopAll(); else startAll(); });
        startBtn.setTextSize(16);
        row2.addView(startBtn, new LinearLayout.LayoutParams(0, dp(40), 2));
        row2.addView(smallButton("가−", v -> { textSize = Math.max(14, textSize - 2); saveSize(); rebuildStyles(); }),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        row2.addView(smallButton("가+", v -> { textSize = Math.min(48, textSize + 2); saveSize(); rebuildStyles(); }),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        row2.addView(smallButton("저장", v -> saveScript()),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        row2.addView(smallButton("지우기", v -> confirmClear()),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        row2.addView(smallButton("넓게", v -> setControlsVisible(false)),
                new LinearLayout.LayoutParams(0, dp(40), 1));
        controls.addView(row2);

        // 3줄: 상태 + 입력 막대
        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        statusView = new TextView(this);
        statusView.setTextSize(12);
        statusView.setSingleLine(true);
        statusView.setEllipsize(TextUtils.TruncateAt.END);
        statusView.setOnClickListener(v -> {
            boolean one = statusView.getMaxLines() == 1;
            statusView.setSingleLine(!one);
            statusView.setMaxLines(one ? 8 : 1);
        });
        levelView = new TextView(this);
        levelView.setTextSize(10);
        levelView.setSingleLine(true);
        row3.addView(statusView, new LinearLayout.LayoutParams(0, -2, 1));
        row3.addView(levelView, new LinearLayout.LayoutParams(dp(90), -2));
        controls.addView(row3);
        root.addView(controls);

        // 메뉴 접었을 때
        miniBar = new LinearLayout(this);
        miniBar.setOrientation(LinearLayout.HORIZONTAL);
        miniStart = smallButton("▶ 시작", v -> { if (listening) stopAll(); else startAll(); });
        miniStart.setTextSize(12);
        Button showMenu = smallButton("메뉴 ▾", v -> setControlsVisible(true));
        showMenu.setTextSize(12);
        miniBar.addView(miniStart, new LinearLayout.LayoutParams(0, dp(30), 1));
        miniBar.addView(showMenu, new LinearLayout.LayoutParams(0, dp(30), 1));
        miniBar.setVisibility(View.GONE);
        root.addView(miniBar);

        // 자막 화면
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

        FrameLayout frame = new FrameLayout(this);
        frame.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        jumpBtn = smallButton("▼ 최신으로", v -> { follow = true; jumpBtn.setVisibility(View.GONE); scrollToEnd(); });
        jumpBtn.setTextSize(14);
        FrameLayout.LayoutParams jp = new FrameLayout.LayoutParams(-2, dp(40), Gravity.BOTTOM | Gravity.END);
        jp.setMargins(0, 0, dp(8), dp(8));
        jumpBtn.setVisibility(View.GONE);
        frame.addView(jumpBtn, jp);
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));

        // 손가락으로 직접 위로 올렸을 때만 따라가기를 멈춤 (자막이 정리되며 화면 높이가 바뀌는 건 무시)
        scroll.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_MOVE) {
                touching = true;
                lastTouch = System.currentTimeMillis();
            } else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                touching = false;
                lastTouch = System.currentTimeMillis();
            }
            return false;
        });
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            if (programmaticScroll) return;
            boolean byUser = touching || System.currentTimeMillis() - lastTouch < 1500;  // 손가락 + 튕김
            if (isAtBottom()) { follow = true; jumpBtn.setVisibility(View.GONE); }
            else if (byUser && y < oy) follow = false;
        });

        setContentView(root);
        updateSettingsLabel();
        setStatus(prefs.getString("key", "").isEmpty()
                ? "⚙ 설정에서 Gemini API 키를 넣어 주세요"
                : "번역할 언어를 고르고 ▶ 시작을 눌러 주세요");

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 10);
        }
    }

    // ───────── 시작 / 멈춤 ─────────

    private String srcMode() { return prefs.getString("srcMode", "bt"); }

    private void startAll() {
        if (prefs.getString("key", "").trim().isEmpty()) {
            setStatus("⚙ 설정에서 Gemini API 키를 먼저 넣어 주세요");
            showSettings();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 10);
            return;
        }
        listening = true;
        everReady = false;
        hintsOff = false;
        refreshStartLabels();

        if ("playback".equals(srcMode())) {
            if (Build.VERSION.SDK_INT < 29) { stopAll(); setStatus("폰 소리 번역은 안드로이드 10 이상에서만 돼요"); return; }
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 11);
            }
            setStatus("다음 창에서 '시작'을 눌러 주세요 (소리만 받아요)");
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(mpm.createScreenCaptureIntent(), 77);
            return;
        }
        if ("bt".equals(srcMode())) {
            boolean ok = openBtMic();
            setStatus(ok ? "블루투스 이어폰 마이크 연결됨 – 번역 서버 연결 중…" : "블루투스 이어폰을 못 찾아서 폰 마이크로 들어요");
        } else {
            setStatus("번역 서버 연결 중…");
        }
        connect();
        ui.postDelayed(this::startAudio, 500);
        ui.post(tick);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 77) return;
        if (res != RESULT_OK || data == null) {
            stopAll();
            setStatus("허용하지 않아서 시작하지 못했어요");
            return;
        }
        CaptureService.onReady = () -> ui.post(() -> {
            if (!listening) return;
            setStatus("폰 소리 받는 중 – 번역 서버 연결 중… (유튜브로 가서 영상을 틀어 주세요)");
            connect();
            startAudio();
            ui.post(tick);
        });
        CaptureService.onFail = () -> ui.post(() -> { stopAll(); setStatus("폰 소리를 받을 권한을 얻지 못했어요"); });
        startForegroundService(new Intent(this, CaptureService.class).putExtra("code", res).putExtra("data", data));
    }

    private void stopAll() {
        listening = false;
        audioRunning = false;
        audioThread = null;
        wsReady = false;
        WebSocket w = ws;
        ws = null;
        if (w != null) try { w.close(1000, "bye"); } catch (Exception ignored) { }
        ui.removeCallbacksAndMessages(null);
        closeBtMic();
        if (CaptureService.projection != null || "playback".equals(srcMode())) {
            stopService(new Intent(this, CaptureService.class));
        }
        closeParagraph();
        levelView.setText("");
        refreshStartLabels();
        setStatus("멈췄어요");
        render();
    }

    @Override
    protected void onDestroy() {
        stopAll();
        super.onDestroy();
    }

    // ───────── 번역 서버 (Gemini Live Translate) ─────────

    private void connect() {
        if (!listening) return;
        final int my = ++sessionNo;
        wsReady = false;
        String key = prefs.getString("key", "").trim();
        Request req = new Request.Builder().url(WS_URL + key).build();
        ws = http.newWebSocket(req, new WebSocketListener() {
            @Override public void onOpen(WebSocket w, Response r) {
                try { w.send(setupJson().toString()); }
                catch (Exception e) { lastError = String.valueOf(e.getMessage()); }
            }
            @Override public void onMessage(WebSocket w, String text) { handle(my, text); }
            @Override public void onMessage(WebSocket w, ByteString bytes) { handle(my, bytes.utf8()); }
            @Override public void onClosing(WebSocket w, int code, String reason) {
                try { w.close(1000, null); } catch (Exception ignored) { }
                ui.post(() -> sessionEnded(my, code, reason));
            }
            @Override public void onFailure(WebSocket w, Throwable t, Response r) {
                String msg = t.getMessage();
                if (r != null) msg = "HTTP " + r.code() + " " + msg;
                final String fm = msg;
                ui.post(() -> sessionEnded(my, -1, fm));
            }
        });
    }

    private JSONObject setupJson() throws Exception {
        String[] cfg = SETUPS[setupIndex];
        JSONObject translation = new JSONObject()
                .put("targetLanguageCode", LANGS[tgtSpin.getSelectedItemPosition()][1])
                .put("echoTargetLanguage", false);
        JSONObject gen = new JSONObject()
                .put("responseModalities", new org.json.JSONArray().put("AUDIO"))
                .put("translationConfig", translation);
        JSONObject setup = new JSONObject().put("model", "models/" + cfg[0]);
        String srcCode = SRC_LANGS[srcSpin.getSelectedItemPosition()][1];
        JSONObject inTr = new JSONObject();
        if (!srcCode.isEmpty() && !hintsOff) {
            // 받아 적기에 '이 소리는 ○○어' 힌트 + 번역 모델에도 같은 안내
            inTr.put("languageCodes", new org.json.JSONArray().put(srcCode));
            String name = SRC_LANGS[srcSpin.getSelectedItemPosition()][0];
            String en = srcCode.equals("en") ? "English" : srcCode.equals("zh") ? "Chinese"
                    : srcCode.equals("ja") ? "Japanese" : "Korean";
            setup.put("systemInstruction", new JSONObject().put("parts", new org.json.JSONArray()
                    .put(new JSONObject().put("text", "The speaker is speaking " + en + " (" + name
                            + "). Treat all input speech as " + en + " and translate it."))));
        }
        if ("gen".equals(cfg[1])) {
            gen.put("inputAudioTranscription", inTr);
            gen.put("outputAudioTranscription", new JSONObject());
        } else {
            setup.put("inputAudioTranscription", inTr);
            setup.put("outputAudioTranscription", new JSONObject());
        }
        setup.put("generationConfig", gen);
        return new JSONObject().put("setup", setup);
    }

    private void handle(int my, String text) {
        if (my != sessionNo) return;
        try {
            JSONObject j = new JSONObject(text);
            if (j.has("setupComplete")) {
                ui.post(() -> {
                    wsReady = true;
                    everReady = true;
                    prefs.edit().putInt("setupIndex", setupIndex).apply();
                    String srcName = SRC_LANGS[srcSpin.getSelectedItemPosition()][0];
                    setStatus("번역 중이에요 (" + SETUPS[setupIndex][0] + ", 입력: "
                            + (hintsOff && srcSpin.getSelectedItemPosition() > 0 ? "자동 감지 – 지정이 거부됨" : srcName) + ")");
                });
                return;
            }
            if (j.has("goAway")) {   // 서버가 곧 연결을 끊겠다고 알림 → 새 연결로 이어가기
                ui.post(() -> { if (my == sessionNo && listening) reconnect("연결 갱신"); });
                return;
            }
            JSONObject sc = j.optJSONObject("serverContent");
            if (sc == null) return;
            JSONObject in = sc.optJSONObject("inputTranscription");
            JSONObject out = sc.optJSONObject("outputTranscription");
            final String src = in != null ? in.optString("text", "") : "";
            final String tr = out != null ? out.optString("text", "") : "";
            if (src.isEmpty() && tr.isEmpty()) return;
            ui.post(() -> onText(src, tr));
        } catch (Exception ignored) { }
    }

    private void sessionEnded(int my, int code, String reason) {
        if (my != sessionNo || !listening) return;
        wsReady = false;
        lastError = (code >= 0 ? "코드 " + code + " " : "") + (reason == null ? "" : reason);
        if (!everReady) {
            String r = String.valueOf(reason).toLowerCase();
            boolean keyProblem = r.contains("api key") || r.contains("permission") || r.contains("401")
                    || r.contains("403") || r.contains("unauthenticated");
            if (keyProblem) {
                stopAll();
                setStatus("API 키를 확인해 주세요: " + shorten(lastError));
                return;
            }
            // 입력 언어 힌트를 서버가 거부했을 수 있음 → 힌트 없이 같은 방식으로 한 번 더
            if (!hintsOff && !SRC_LANGS[srcSpin.getSelectedItemPosition()][1].isEmpty()) {
                hintsOff = true;
                setStatus("입력 언어 지정 없이 다시 연결 중… (" + shorten(lastError) + ")");
                ui.postDelayed(this::connect, 300);
                return;
            }
            // 설정이 안 맞았을 수 있음 → 다음 연결 방식으로
            setupIndex++;
            if (setupIndex >= SETUPS.length) {
                setupIndex = 0;
                stopAll();
                setStatus("번역 서버에 연결하지 못했어요: " + shorten(lastError));
                return;
            }
            setStatus("다른 방식으로 다시 연결 중… (" + shorten(lastError) + ")");
            ui.postDelayed(this::connect, 300);
            return;
        }
        reconnect("끊겨서 다시 연결 중 (" + shorten(lastError) + ")");
    }

    private void reconnect(String why) {
        setStatus(why + "…");
        WebSocket old = ws;
        ui.postDelayed(() -> {
            connect();
            if (old != null) ui.postDelayed(() -> { try { old.close(1000, null); } catch (Exception ignored) { } }, 1500);
        }, 300);
    }

    // ───────── 소리 받기 ─────────

    private void startAudio() {
        if (!listening || audioRunning) return;
        audioRunning = true;
        audioThread = new Thread(this::audioLoop, "audio");
        audioThread.start();
    }

    private void audioLoop() {
        String mode = srcMode();
        int min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(min, SR) * 2;
        AudioRecord rec;
        try {
            if ("playback".equals(mode)) {
                MediaProjection mp = CaptureService.projection;
                if (mp == null) throw new Exception("폰 소리 권한이 없어요");
                AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(mp)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                        .build();
                rec = new AudioRecord.Builder()
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(SR)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                .build())
                        .setBufferSizeInBytes(bufSize)
                        .setAudioPlaybackCaptureConfig(cfg)
                        .build();
            } else {
                boolean bt = "bt".equals(mode);
                rec = new AudioRecord(bt ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.MIC,
                        SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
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
            }
            rec.startRecording();
        } catch (Exception e) {
            ui.post(() -> { stopAll(); setStatus("소리를 받지 못했어요: " + shorten(e.getMessage())); });
            return;
        }

        byte[] chunk = new byte[SR / 10 * 2];   // 0.1초씩 보냄
        while (audioRunning) {
            int got = 0;
            while (got < chunk.length && audioRunning) {
                int r = rec.read(chunk, got, chunk.length - got);
                if (r <= 0) break;
                got += r;
            }
            if (got <= 0) continue;

            double sum = 0;
            for (int i = 0; i + 1 < got; i += 2) {
                short v = (short) ((chunk[i] & 0xff) | (chunk[i + 1] << 8));
                sum += (double) v * v;
            }
            float rms = (float) Math.sqrt(sum / Math.max(1, got / 2));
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

            WebSocket w = ws;
            if (w != null && wsReady) {
                try {
                    String b64 = Base64.encodeToString(chunk, 0, got, Base64.NO_WRAP);
                    JSONObject msg = new JSONObject().put("realtimeInput", new JSONObject()
                            .put("audio", new JSONObject().put("data", b64).put("mimeType", "audio/pcm;rate=16000")));
                    w.send(msg.toString());
                } catch (Exception ignored) { }
            }
        }
        try { rec.stop(); } catch (Exception ignored) { }
        rec.release();
    }

    private boolean openBtMic() {
        try { am.setMode(AudioManager.MODE_IN_COMMUNICATION); } catch (Exception ignored) { }
        if (Build.VERSION.SDK_INT >= 31) {
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                int t = d.getType();
                if ((t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == AudioDeviceInfo.TYPE_BLE_HEADSET)
                        && am.setCommunicationDevice(d)) return true;
            }
            return false;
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

    // ───────── 자막 만들기 ─────────

    /** 원문/번역 글자가 조금씩 도착하면 '지금 문단'에 붙이고, 문장이 끝나면 위로 올림 */
    private void onText(String src, String tr) {
        curSrc.append(src);
        curTr.append(tr);
        lastText = System.currentTimeMillis();
        String t = curTr.toString().trim();
        if (t.length() >= 40 && endsSentence(t) && !tr.isEmpty()) closeParagraph();
        else if (t.length() >= 220) closeParagraph();
        render();
    }

    private static boolean endsSentence(String t) {
        char c = t.charAt(t.length() - 1);
        return c == '.' || c == '?' || c == '!' || c == '。' || c == '？' || c == '！' || c == '…';
    }

    /** 0.5초마다: 한동안 새 글자가 없으면 지금 문단을 마무리 */
    private final Runnable tick = new Runnable() {
        public void run() {
            if (!listening) return;
            if ((curSrc.length() > 0 || curTr.length() > 0)
                    && System.currentTimeMillis() - lastText > 2500) {
                closeParagraph();
                render();
            }
            if (!follow && !touching && System.currentTimeMillis() - lastTouch > RESUME_MS) {
                follow = true;
                jumpBtn.setVisibility(View.GONE);
                scrollToEnd();
            }
            ui.postDelayed(this, 500);
        }
    };

    private void closeParagraph() {
        String s = curSrc.toString().trim();
        String t = curTr.toString().trim();
        curSrc.setLength(0);
        curTr.setLength(0);
        if (s.isEmpty() && t.isEmpty()) return;
        log.append("[").append(new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREA)
                .format(new java.util.Date())).append("]\n");
        if (!s.isEmpty()) log.append(s).append("\n");
        if (!t.isEmpty()) log.append("→ ").append(t).append("\n");
        log.append("\n");
        if (!s.isEmpty()) transcript.append(styled(s + "\n", Color.GRAY, textSize - 6, false));
        if (!t.isEmpty()) transcript.append(styled(t + "\n", Color.WHITE, textSize, true));
        transcript.append("\n");
        if (transcript.length() > 30000) transcript.delete(0, transcript.length() - 24000);
    }

    private SpannableStringBuilder styled(String s, int color, int size, boolean bold) {
        SpannableStringBuilder sb = new SpannableStringBuilder(s);
        sb.setSpan(new ForegroundColorSpan(color), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new AbsoluteSizeSpan(size, true), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) sb.setSpan(new StyleSpan(Typeface.BOLD), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /** 글자 크기를 바꾸면 이미 있는 자막도 새 크기로 */
    private void rebuildStyles() {
        for (AbsoluteSizeSpan sp : transcript.getSpans(0, transcript.length(), AbsoluteSizeSpan.class)) {
            int a = transcript.getSpanStart(sp), b = transcript.getSpanEnd(sp);
            boolean big = transcript.getSpans(a, b, StyleSpan.class).length > 0;
            transcript.removeSpan(sp);
            transcript.setSpan(new AbsoluteSizeSpan(big ? textSize : textSize - 6, true), a, b,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        render();
    }

    private void render() {
        transcriptView.setText(transcript);
        SpannableStringBuilder live = new SpannableStringBuilder();
        String s = curSrc.toString().trim(), t = curTr.toString().trim();
        if (!s.isEmpty()) live.append(styled(s + "\n", Color.rgb(140, 170, 200), textSize - 6, false));
        if (!t.isEmpty()) live.append(styled(t, Color.rgb(170, 220, 255), textSize, true));
        liveView.setText(live);
        if (follow) scrollToEnd();
        else jumpBtn.setVisibility(View.VISIBLE);
    }

    private boolean isAtBottom() {
        View child = scroll.getChildAt(0);
        if (child == null) return true;
        return child.getBottom() - (scroll.getHeight() + scroll.getScrollY()) <= dp(40);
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

    // ───────── 스크립트 저장 ─────────

    private void confirmClear() {
        if (log.length() == 0 && transcript.length() == 0) return;
        new AlertDialog.Builder(this)
                .setMessage("화면의 자막을 지울까요?\n저장하지 않은 내용은 사라져요.")
                .setPositiveButton("저장하고 지우기", (d, w) -> { if (saveScript()) clearAll(); })
                .setNeutralButton("그냥 지우기", (d, w) -> clearAll())
                .setNegativeButton("취소", null)
                .show();
    }

    private void clearAll() {
        transcript.clear();
        log.setLength(0);
        follow = true;
        jumpBtn.setVisibility(View.GONE);
        render();
    }

    /** 지금까지의 원문+번역을 '다운로드/실시간번역' 폴더에 텍스트 파일로 저장 */
    private boolean saveScript() {
        closeParagraph();
        render();
        if (log.length() == 0) { setStatus("저장할 자막이 아직 없어요"); return false; }
        java.util.Date now = new java.util.Date();
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.KOREA).format(now);
        String fileName = "번역_" + stamp + ".txt";
        String header = "실시간 번역 기록\n"
                + new java.text.SimpleDateFormat("yyyy년 M월 d일 HH:mm", java.util.Locale.KOREA).format(now) + "\n"
                + "입력: " + SRC_LANGS[srcSpin.getSelectedItemPosition()][0]
                + "  →  번역: " + LANGS[tgtSpin.getSelectedItemPosition()][0] + "\n"
                + "────────────────────\n\n";
        byte[] data = (header + log).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            android.net.Uri uri;
            String where;
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName);
                cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(android.provider.MediaStore.Downloads.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS + "/실시간번역");
                uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new Exception("파일을 만들지 못했어요");
                try (java.io.OutputStream os = getContentResolver().openOutputStream(uri)) { os.write(data); }
                where = "다운로드 > 실시간번역 > " + fileName;
            } else {
                java.io.File dir = new java.io.File(getExternalFilesDir(null), "실시간번역");
                dir.mkdirs();
                java.io.File f = new java.io.File(dir, fileName);
                try (java.io.FileOutputStream os = new java.io.FileOutputStream(f)) { os.write(data); }
                uri = null;
                where = f.getAbsolutePath();
            }
            final android.net.Uri fu = uri;
            AlertDialog.Builder bld = new AlertDialog.Builder(this)
                    .setTitle("저장했어요")
                    .setMessage(where + "\n\n내 파일 앱의 '다운로드' 폴더에서 볼 수 있어요.")
                    .setPositiveButton("확인", null);
            if (fu != null) {
                bld.setNeutralButton("공유하기", (d, w) -> {
                    Intent share = new Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_STREAM, fu)
                            .putExtra(Intent.EXTRA_SUBJECT, fileName)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(share, "번역 기록 보내기"));
                });
            }
            bld.show();
            setStatus("저장했어요: " + where);
            return true;
        } catch (Exception e) {
            setStatus("저장하지 못했어요: " + shorten(e.getMessage()));
            return false;
        }
    }

    // ───────── 설정 ─────────

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, 0);

        TextView kLabel = new TextView(this);
        kLabel.setText("Gemini API 키");
        box.addView(kLabel);
        TextView keyLink = new TextView(this);
        android.text.SpannableString ls = new android.text.SpannableString("🔗 키 만들기·확인하러 가기 (Google AI Studio)");
        ls.setSpan(new android.text.style.UnderlineSpan(), 0, ls.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        keyLink.setText(ls);
        keyLink.setTextColor(Color.rgb(120, 180, 255));
        keyLink.setTextSize(15);
        keyLink.setPadding(0, dp(6), 0, dp(6));
        keyLink.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://aistudio.google.com/app/apikey")));
            } catch (Exception e) {
                setStatus("브라우저를 열지 못했어요: aistudio.google.com/app/apikey");
            }
        });
        box.addView(keyLink);
        TextView guide = new TextView(this);
        guide.setText("1. 위 링크를 눌러 구글 계정으로 로그인해요.\n"
                + "2. 'API 키 만들기'(Create API key)를 눌러요. 이미 만든 키가 보이면 그 키를 눌러도 돼요.\n"
                + "3. 'AQ.'로 시작하는 키를 '키 복사'로 복사해요.\n"
                + "4. 이 앱으로 돌아와 아래 칸에 붙여넣고 '저장'을 눌러요.\n"
                + "※ 키는 비밀번호와 같아요. 채팅이나 캡처로 다른 사람에게 보내지 마세요.");
        guide.setTextSize(13);
        guide.setLineSpacing(dp(2), 1f);
        guide.setPadding(0, 0, 0, dp(6));
        box.addView(guide);
        EditText keyEt = new EditText(this);
        keyEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        String saved = prefs.getString("key", "");
        keyEt.setHint(saved.isEmpty() ? "키 붙여넣기" : "저장된 키 있음 (바꿀 때만 붙여넣기)");
        box.addView(keyEt);

        TextView sLabel = new TextView(this);
        sLabel.setText("\n소리 받는 곳");
        box.addView(sLabel);
        RadioGroup sRg = new RadioGroup(this);
        String[][] opts = {{"bt", "블루투스 이어폰 마이크 (회의 헤드셋 소리)"},
                {"phone", "폰 마이크"},
                {"playback", "폰에서 나오는 소리 (유튜브 등)"}};
        for (int i = 0; i < opts.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(opts[i][1]);
            rb.setId(400 + i);
            sRg.addView(rb);
            if (opts[i][0].equals(srcMode())) sRg.check(400 + i);
        }
        box.addView(sRg);

        TextView note = new TextView(this);
        note.setText("\n키는 이 폰 안에만 저장되고, 앱을 업데이트해도 지워지지 않아요.");
        note.setTextSize(12);
        box.addView(note);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("설정")
                .setView(sv)
                .setPositiveButton("저장", (d, w) -> {
                    String k = keyEt.getText().toString().trim();
                    SharedPreferences.Editor e = prefs.edit();
                    if (!k.isEmpty()) e.putString("key", k);   // 비워 두면 기존 키 유지
                    int id = sRg.getCheckedRadioButtonId();
                    e.putString("srcMode", id >= 400 ? opts[id - 400][0] : "bt");
                    e.apply();
                    updateSettingsLabel();
                    if (listening) { stopAll(); setStatus("설정이 바뀌어서 멈췄어요. 다시 시작을 눌러 주세요."); }
                    else setStatus(prefs.getString("key", "").isEmpty() ? "API 키를 넣어 주세요" : "저장했어요. ▶ 시작을 눌러 주세요");
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void updateSettingsLabel() {
        String m = srcMode();
        settingsBtn.setText("⚙ " + ("playback".equals(m) ? "폰 소리" : "phone".equals(m) ? "폰 마이크" : "이어폰"));
    }

    // ───────── 작은 도우미 ─────────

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
        miniStart.setText(listening ? "■ 멈춤" : "▶ 시작");
    }

    private void saveSize() { prefs.edit().putInt("size", textSize).apply(); }

    private void setStatus(String s) { statusView.setText(s); }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() > 140 ? s.substring(0, 140) + "…" : s;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
