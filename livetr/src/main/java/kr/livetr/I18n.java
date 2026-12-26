package kr.livetr;

import java.util.HashMap;

/** 앱 화면 글자 번역표: 한국어(원문) → 영어, 중국어, 일본어 */
public final class I18n {
    /** 0 = 한국어, 1 = English, 2 = 中文, 3 = 日本語 */
    public static volatile int lang = 0;

    private static final String[][] TABLE = {
            {"실시간 번역 중", "Live translation running", "正在实时翻译", "リアルタイム翻訳中"},
            {"소리를 듣고 번역하고 있어요. 누르면 앱으로 돌아가요.", "Listening and translating. Tap to return to the app.", "正在收听并翻译。点击返回应用。", "音声を聞いて翻訳しています。タップするとアプリに戻ります。"},
            {"번역 음성 켬", "Translated voice on", "已开启翻译语音", "翻訳音声オン"},
            {"번역 음성 끔", "Translated voice off", "已关闭翻译语音", "翻訳音声オフ"},
            {"\n번역 음성 (🔊 버튼으로 켜고 끄기)", "\nTranslated voice (turn on/off with 🔊)", "\n翻译语音（用 🔊 按钮开关）", "\n翻訳音声（🔊 ボタンでオン・オフ）"},
            {"이어폰으로 듣기", "Play through earbuds", "用耳机收听", "イヤホンで聞く"},
            {"휴대폰 스피커로 듣기", "Play through phone speaker", "用手机扬声器收听", "本体のスピーカーで聞く"},
            {"번역 음성 크기: ", "Voice volume: ", "翻译语音音量：", "翻訳音声の音量："},
            {"번역 음성이 나올 때 다른 소리(유튜브 등) 줄이기", "Lower other sounds (YouTube, etc.) while the voice plays", "播放翻译语音时降低其他声音（YouTube 等）", "翻訳音声の再生中は他の音（YouTube など）を小さくする"},
            {"폰 마이크로 들으면서 휴대폰 스피커로 내보내면, 번역 음성이 다시 마이크로 들어가 원문 자막에 섞일 수 있어요.", "With the phone mic and phone speaker together, the translated voice can be picked up again and mixed into the original captions.", "同时使用手机麦克风和手机扬声器时，翻译语音可能被麦克风再次收到，混入原文字幕。", "本体のマイクとスピーカーを一緒に使うと、翻訳音声がまたマイクに入り、原文の字幕に混ざることがあります。"},
            {"소리 설정 초기화", "Reset audio settings", "重置声音设置", "音声設定をリセット"},
            {"입력 언어가 바뀌어서 멈췄어요. 다시 시작을 눌러 주세요.", "Input language changed, so translation stopped. Tap Start again.", "输入语言已更改，已停止。请再次点击开始。", "入力言語が変わったので停止しました。もう一度開始を押してください。"},
            {"번역 언어가 바뀌어서 멈췄어요. 다시 시작을 눌러 주세요.", "Translation language changed, so translation stopped. Tap Start again.", "翻译语言已更改，已停止。请再次点击开始。", "翻訳言語が変わったので停止しました。もう一度開始を押してください。"},
            {"▶ 시작", "▶ Start", "▶ 开始", "▶ 開始"},
            {"가−", "A−", "字−", "字−"},
            {"가+", "A+", "字+", "字+"},
            {"저장", "Save", "保存", "保存"},
            {"지우기", "Clear", "清除", "消去"},
            {"넓게", "Wide", "全屏", "広く"},
            {"메뉴 ▾", "Menu ▾", "菜单 ▾", "メニュー ▾"},
            {"▼ 최신으로", "▼ Latest", "▼ 最新", "▼ 最新へ"},
            {"⚙ 설정에서 Gemini API 키를 넣어 주세요", "Enter your Gemini API key in ⚙ Settings", "请在 ⚙ 设置中输入 Gemini API 密钥", "⚙ 設定で Gemini API キーを入力してください"},
            {"번역할 언어를 고르고 ▶ 시작을 눌러 주세요", "Choose languages and tap ▶ Start", "选择语言后点击 ▶ 开始", "言語を選んで ▶ 開始を押してください"},
            {"⚙ 설정에서 Gemini API 키를 먼저 넣어 주세요", "Please enter your Gemini API key in ⚙ Settings first", "请先在 ⚙ 设置中输入 Gemini API 密钥", "先に ⚙ 設定で Gemini API キーを入力してください"},
            {"폰 소리 번역은 안드로이드 10 이상에서만 돼요", "Phone audio translation needs Android 10 or later", "手机声音翻译需要 Android 10 或更高版本", "端末の音声の翻訳は Android 10 以上で使えます"},
            {"다음 창에서 '시작'을 눌러 주세요 (소리만 받아요)", "Tap 'Start' on the next screen (only audio is captured)", "请在下一个窗口点击“开始”（只获取声音）", "次の画面で「開始」を押してください（音声のみ取得します）"},
            {"블루투스 이어폰 마이크 연결됨 – 번역 서버 연결 중…", "Bluetooth earbud mic connected – connecting to translation server…", "蓝牙耳机麦克风已连接 – 正在连接翻译服务器…", "Bluetoothイヤホンのマイクに接続 – 翻訳サーバーに接続中…"},
            {"블루투스 이어폰을 못 찾아서 폰 마이크로 들어요", "Bluetooth earbuds not found, using the phone mic", "未找到蓝牙耳机，使用手机麦克风", "Bluetoothイヤホンが見つからないため、本体のマイクを使います"},
            {"번역 서버 연결 중…", "Connecting to translation server…", "正在连接翻译服务器…", "翻訳サーバーに接続中…"},
            {"허용하지 않아서 시작하지 못했어요", "Not allowed, so it couldn't start", "未获允许，无法开始", "許可されなかったため開始できませんでした"},
            {"폰 소리 받는 중 – 번역 서버 연결 중… (유튜브로 가서 영상을 틀어 주세요)", "Capturing phone audio – connecting… (go to YouTube and play a video)", "正在获取手机声音 – 正在连接…（请去 YouTube 播放视频）", "端末の音声を取得中 – 接続中…（YouTubeで動画を再生してください）"},
            {"폰 소리를 받을 권한을 얻지 못했어요", "Couldn't get permission to capture phone audio", "无法获得获取手机声音的权限", "端末の音声を取得する権限を得られませんでした"},
            {"멈췄어요", "Stopped", "已停止", "停止しました"},
            {"번역 중이에요 (", "Translating (", "正在翻译（", "翻訳中（"},
            {", 입력: ", ", input: ", "，输入：", "、入力："},
            {"자동 감지 – 지정이 거부됨", "auto-detect – choice was rejected", "自动检测 – 指定被拒绝", "自動検出 – 指定が拒否されました"},
            {"연결 갱신", "Refreshing connection", "正在刷新连接", "接続を更新中"},
            {"코드 ", "code ", "代码 ", "コード "},
            {"API 키를 확인해 주세요: ", "Please check your API key: ", "请检查 API 密钥：", "API キーを確認してください："},
            {"입력 언어 지정 없이 다시 연결 중… (", "Reconnecting without the input language… (", "不指定输入语言重新连接中…（", "入力言語の指定なしで再接続中…（"},
            {"번역 서버에 연결하지 못했어요: ", "Couldn't connect to the translation server: ", "无法连接翻译服务器：", "翻訳サーバーに接続できませんでした："},
            {"다른 방식으로 다시 연결 중… (", "Reconnecting another way… (", "正在用其他方式重新连接…（", "別の方法で再接続中…（"},
            {"끊겨서 다시 연결 중 (", "Disconnected, reconnecting (", "连接中断，正在重新连接（", "切断されたので再接続中（"},
            {"폰 소리 권한이 없어요", "No permission to capture phone audio", "没有获取手机声音的权限", "端末の音声の権限がありません"},
            {"소리를 받지 못했어요: ", "Couldn't capture audio: ", "无法获取声音：", "音声を取得できませんでした："},
            {"입력 ", "In ", "输入 ", "入力 "},
            {"화면의 자막을 지울까요?\n저장하지 않은 내용은 사라져요.", "Clear the captions?\nAnything not saved will be lost.", "要清除字幕吗？\n未保存的内容将会丢失。", "字幕を消去しますか？\n保存していない内容は失われます。"},
            {"저장하고 지우기", "Save and clear", "保存后清除", "保存して消去"},
            {"그냥 지우기", "Just clear", "直接清除", "そのまま消去"},
            {"취소", "Cancel", "取消", "キャンセル"},
            {"저장할 자막이 아직 없어요", "No captions to save yet", "还没有可保存的字幕", "保存する字幕がまだありません"},
            {"번역_", "translation_", "翻译_", "翻訳_"},
            {"실시간 번역 기록\n", "Live translation transcript\n", "实时翻译记录\n", "リアルタイム翻訳の記録\n"},
            {"yyyy년 M월 d일 HH:mm", "yyyy-MM-dd HH:mm", "yyyy年M月d日 HH:mm", "yyyy年M月d日 HH:mm"},
            {"입력: ", "Input: ", "输入：", "入力："},
            {"  →  번역: ", "  →  Translation: ", "  →  翻译：", "  →  翻訳："},
            {"파일을 만들지 못했어요", "Couldn't create the file", "无法创建文件", "ファイルを作成できませんでした"},
            {"다운로드 > LiveTranslate > ", "Download > LiveTranslate > ", "下载 > LiveTranslate > ", "ダウンロード > LiveTranslate > "},
            {"저장했어요", "Saved", "已保存", "保存しました"},
            {"\n\n내 파일 앱의 '다운로드' 폴더에서 볼 수 있어요.", "\n\nYou can find it in the Download folder of your Files app.", "\n\n可以在“我的文件”应用的“下载”文件夹中查看。", "\n\nファイルアプリの「ダウンロード」フォルダで見られます。"},
            {"확인", "OK", "确定", "OK"},
            {"공유하기", "Share", "分享", "共有"},
            {"번역 기록 보내기", "Send transcript", "发送翻译记录", "翻訳記録を送る"},
            {"저장했어요: ", "Saved: ", "已保存：", "保存しました："},
            {"저장하지 못했어요: ", "Couldn't save: ", "无法保存：", "保存できませんでした："},
            {"Gemini API 키", "Gemini API key", "Gemini API 密钥", "Gemini API キー"},
            {"🔗 키 만들기·확인하러 가기 (Google AI Studio)", "🔗 Create or view your key (Google AI Studio)", "🔗 创建或查看密钥（Google AI Studio）", "🔗 キーを作成・確認する（Google AI Studio）"},
            {"브라우저를 열지 못했어요: aistudio.google.com/app/apikey", "Couldn't open the browser: aistudio.google.com/app/apikey", "无法打开浏览器：aistudio.google.com/app/apikey", "ブラウザを開けませんでした：aistudio.google.com/app/apikey"},
            {"1. 위 링크를 눌러 구글 계정으로 로그인해요.\n", "1. Tap the link above and sign in with your Google account.\n", "1. 点击上方链接，用 Google 账号登录。\n", "1. 上のリンクを押して Google アカウントでログインします。\n"},
            {"2. 'API 키 만들기'(Create API key)를 눌러요. 이미 만든 키가 보이면 그 키를 눌러도 돼요.\n", "2. Tap 'Create API key'. If you already have a key, you can tap that one.\n", "2. 点击“创建 API 密钥”(Create API key)。如果已有密钥，也可以点那个密钥。\n", "2. 「API キーを作成」(Create API key)を押します。作成済みのキーがあればそれを押してもかまいません。\n"},
            {"3. 'AQ.'로 시작하는 키를 '키 복사'로 복사해요.\n", "3. Copy the key that starts with 'AQ.' using 'Copy key'.\n", "3. 用“复制密钥”复制以“AQ.”开头的密钥。\n", "3. 「AQ.」で始まるキーを「キーをコピー」でコピーします。\n"},
            {"4. 이 앱으로 돌아와 아래 칸에 붙여넣고 '저장'을 눌러요.\n", "4. Come back to this app, paste it in the box below and tap 'Save'.\n", "4. 回到本应用，粘贴到下方输入框并点击“保存”。\n", "4. このアプリに戻り、下の欄に貼り付けて「保存」を押します。\n"},
            {"※ 키는 비밀번호와 같아요. 채팅이나 캡처로 다른 사람에게 보내지 마세요.", "※ Your key is like a password. Don't send it to anyone by chat or screenshot.", "※ 密钥就像密码。请不要通过聊天或截图发给他人。", "※ キーはパスワードと同じです。チャットやスクリーンショットで他人に送らないでください。"},
            {"키 붙여넣기", "Paste key", "粘贴密钥", "キーを貼り付け"},
            {"저장된 키 있음 (바꿀 때만 붙여넣기)", "Key saved (paste only to change it)", "已保存密钥（仅更换时粘贴）", "キー保存済み（変更するときだけ貼り付け）"},
            {"\n소리 받는 곳", "\nAudio source", "\n声音来源", "\n音声の取得元"},
            {"블루투스 이어폰 마이크 (회의 헤드셋 소리)", "Bluetooth earbud mic (meeting headset audio)", "蓝牙耳机麦克风（会议耳机声音）", "Bluetoothイヤホンのマイク（会議ヘッドセットの音）"},
            {"폰 마이크", "Phone mic", "手机麦克风", "本体のマイク"},
            {"폰에서 나오는 소리 (유튜브 등)", "Audio playing on the phone (YouTube, etc.)", "手机播放的声音（YouTube 等）", "端末で再生中の音（YouTube など）"},
            {"말하지 않을 때 아래 '지금 소리' 숫자보다 조금 크게 맞추면 잡음이 안 넘어가요. 말소리까지 끊기면 낮춰 주세요.", "Set it a little above the 'Current level' shown while nobody is speaking to keep noise out. Lower it if speech gets cut off.", "在无人说话时，把它调得比下方“当前声音”数值稍高，就不会传送杂音。如果连说话声也被切断，请调低。", "誰も話していないときの下の「現在の音」の数値より少し大きく設定すると雑音が送られません。話し声まで途切れる場合は下げてください。"},
            {"지금 소리: ", "Current level: ", "当前声音：", "現在の音："},
            {"시작하면 보여요", "shown after Start", "开始后显示", "開始すると表示されます"},
            {"\n입력 크기 (소리 키우기): ", "\nInput volume (boost): ", "\n输入音量（放大）：", "\n入力の大きさ（増幅）："},
            {"배", "×", "倍", "倍"},
            {"\n작은 소리 무시: ", "\nIgnore quiet sounds: ", "\n忽略小声音：", "\n小さな音を無視："},
            {"끔", "Off", "关", "オフ"},
            {"\n앱 언어", "\nApp language", "\n应用语言", "\nアプリの言語"},
            {"\n키는 이 폰 안에만 저장되고, 앱을 업데이트해도 지워지지 않아요.", "\nYour key is stored only on this phone and stays after app updates.", "\n密钥只保存在这部手机上，更新应用后也不会删除。", "\nキーはこの端末にだけ保存され、アプリを更新しても消えません。"},
            {"설정", "Settings", "设置", "設定"},
            {"설정이 바뀌어서 멈췄어요. 다시 시작을 눌러 주세요.", "Settings changed, so translation stopped. Tap Start again.", "设置已更改，已停止。请再次点击开始。", "設定が変わったので停止しました。もう一度開始を押してください。"},
            {"API 키를 넣어 주세요", "Please enter an API key", "请输入 API 密钥", "API キーを入力してください"},
            {"저장했어요. ▶ 시작을 눌러 주세요", "Saved. Tap ▶ Start", "已保存。请点击 ▶ 开始", "保存しました。▶ 開始を押してください"},
            {"⚙ 설정", "⚙ Settings", "⚙ 设置", "⚙ 設定"},
            {"■ 멈춤", "■ Stop", "■ 停止", "■ 停止"},
            {"한국어", "Korean", "韩语", "韓国語"},
            {"영어", "English", "英语", "英語"},
            {"일본어", "Japanese", "日语", "日本語"},
            {"중국어(간체)", "Chinese (Simplified)", "中文（简体）", "中国語（簡体字）"},
            {"중국어(번체)", "Chinese (Traditional)", "中文（繁体）", "中国語（繁体字）"},
            {"스페인어", "Spanish", "西班牙语", "スペイン語"},
            {"프랑스어", "French", "法语", "フランス語"},
            {"독일어", "German", "德语", "ドイツ語"},
            {"베트남어", "Vietnamese", "越南语", "ベトナム語"},
            {"태국어", "Thai", "泰语", "タイ語"},
            {"인도네시아어", "Indonesian", "印尼语", "インドネシア語"},
            {"러시아어", "Russian", "俄语", "ロシア語"},
            {"이탈리아어", "Italian", "意大利语", "イタリア語"},
            {"포르투갈어(브라질)", "Portuguese (Brazil)", "葡萄牙语（巴西）", "ポルトガル語（ブラジル）"},
            {"자동 감지", "Auto-detect", "自动检测", "自動検出"},
            {"중국어", "Chinese", "中文", "中国語"},
            {"폰 소리 번역", "Phone audio translation", "手机声音翻译", "端末の音声の翻訳"},
            {"폰에서 나오는 소리를 번역 중", "Translating audio playing on the phone", "正在翻译手机播放的声音", "端末で再生中の音を翻訳中"},
            {"앱에서 '멈춤'을 누르면 끝나요", "Tap 'Stop' in the app to end", "在应用中点击“停止”即可结束", "アプリで「停止」を押すと終了します"}
    };

    private static final HashMap<String, String[]> MAP = new HashMap<>();
    static {
        for (String[] r : TABLE) MAP.put(r[0], r);
    }

    public static String t(String ko) {
        if (lang == 0 || ko == null) return ko;
        String[] r = MAP.get(ko);
        if (r == null || lang >= r.length) return ko;
        return r[lang];
    }

    private I18n() { }
}
