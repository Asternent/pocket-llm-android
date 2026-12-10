# PocketLLM

工程師終端風格的原生 Android 多供應商 LLM 聊天客戶端，採用 **Kotlin + Jetpack Compose + Material 3** 打造。

## 視覺與介面設計

- **Ink & Phosphor 終端配色**：預設深墨藍底（`#0B1422`）搭配琥珀色強調（`#FFB547`），亦提供冷灰紙帶淺色模式與跟隨系統選項。
- **全等寬排版**：內嵌 **JetBrains Mono**（Regular / Medium / Bold），以字重與灰階建立階層。
- **行首符號區分角色**：使用者訊息以琥珀色 `>` 開頭（長按複製），AI 回覆對齊文字欄並搭配左側狀態細線與硬切閃爍方塊游標。
- **vim / tmux 風格狀態列**：顯示模式區塊（`就緒` / `生成中` / `錯誤`）、`供應商/模型 ▾` 快速切換，生成中即時跳動 `tok/s` 與耗時，閒置時顯示對話累計 Token（點擊開啟 `~/stats` 統計面板）。
- **開機日誌歡迎頁**：列出當前供應商、協議、端點、模型與金鑰狀態，支援單鍵切換供應商與 `$` 快速提問指令。

## 核心功能

- **多供應商設定檔與三種原生協議**：
  - 獨立保存多個供應商設定（預設含 **OpenAI、DeepSeek、Gemini、Claude、OpenRouter、Ollama**，並可自由 `+ 新增`／編輯／刪除自訂供應商），切換不會覆蓋彼此的 API Key 與模型清單。
  - 原生支援 **OpenAI 相容**、**Anthropic（Claude `/v1/messages`）** 與 **Gemini 原生（`streamGenerateContent`）** 三種串流與 `/models` 協議。
- **速度與 Token 消耗詳細統計**：
  - 自動帶入 `stream_options.include_usage` 取得真實 API 用量（若舊代理不支援會自動降級重試；伺服器未回傳時誠實標註 `~` 本機估算值）。
  - 每則回覆底部顯示精簡指標行（`tok/s`、`↑輸入 ↓輸出`、首字延遲），點擊展開完整明細（模型、生成速度、首字延遲與總耗時、輸入／輸出／總計 Token、Prompt Cache 命中、思考 Token、結束原因）。
  - 支援工作階段累計統計面板（`~/stats`）與 `~/sessions` 抽屜累計 Token 標記，亦可在 `~/config` 自由開關指標顯示。
- **可調節思考深度**：支援五段調節（`自動` / `關閉` / `低` / `中` / `高`），自動依協議對應 `reasoning_effort`（OpenAI 相容）、`thinking.budget_tokens`（Anthropic，自動調整 `max_tokens` 並省略衝突的 `temperature`）或 `thinkingConfig.thinkingBudget + includeThoughts`（Gemini 原生），不支援思考參數的模型會自動降級重試；狀態列可直接點擊 `思考:xx` 開啟 `~/thinking` 快速切換。
- **推理模型與終端 Markdown**：支援 OpenAI `reasoning_content`、Anthropic `thinking_delta`、Gemini `thought` 思考折疊卡片，以及保留 `#` 標題與外框程式碼區塊的零依賴 Markdown 渲染器。

## 專案結構

```text
app/src/main/java/com/pocketllm/chat/
├── MainActivity.kt                  # 單 Activity 入口、Edge-to-Edge 與路由切換
├── data/
│   ├── model/
│   │   ├── ChatModels.kt            # 多供應商設定檔、訊息、效能指標與舊版遷移
│   │   └── MetricsUtils.kt          # CJK+Latin Token 估算器與指標格式化
│   ├── remote/
│   │   ├── ApiEndpointResolver.kt   # OpenAI / Anthropic / Gemini 端點正規化
│   │   ├── OpenAiCompatClient.kt    # OpenAI 相容 SSE 串流與 usage 自動降級
│   │   ├── AnthropicClient.kt       # Anthropic Claude 原生 /v1/messages 客戶端
│   │   ├── GeminiNativeClient.kt    # Google Gemini 原生 streamGenerateContent 客戶端
│   │   └── MultiProviderLlmClient.kt# 依供應商協議自動分派的路由客戶端
│   └── local/LocalStorage.kt        # SharedPreferences 設定儲存與對話 JSON 儲存
└── ui/
    ├── ChatViewModel.kt             # 多供應商切換、串流與即時／累計指標追蹤
    ├── theme/Theme.kt               # Ink & Phosphor / Paper tape 配色與 JetBrains Mono 排版
    ├── components/
    │   ├── AppIcons.kt              # 方頭細線向量圖示
    │   ├── TermComponents.kt        # 閃爍游標、ASCII Spinner、反白 Token 與終端按鈕
    │   ├── MarkdownText.kt          # 零依賴終端風 Markdown 解析與渲染元件
    │   └── MessageItem.kt           # 訊息區塊、思考折疊與可展開效能明細
    ├── screens/
    │   ├── ChatScreen.kt            # 主對話頁、狀態列、fzf 供應商/模型切換與 ~/stats 面板
    │   └── SettingsScreen.kt        # ~/config 多供應商管理、協議切換與自繪溫度拉桿
    └── previews/
        └── ScreenPreviews.kt        # Compose @Preview（深／淺色對話、開機頁、設定頁）
```

## 建置與執行

- **需求環境**：JDK 17、Android SDK 34（minSdk 26 / Android 8.0+）
- **執行單元測試與建置 Debug APK**：

```bash
./gradlew testDebugUnitTest assembleDebug
```

- 建置完成後，Debug APK 位於 `app/build/outputs/apk/debug/app-debug.apk`。
