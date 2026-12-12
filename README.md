# PocketLLM

**English** | [繁體中文](#繁體中文)

A minimal, engineer-terminal-styled native LLM chat client for **Android** (Kotlin + Jetpack Compose) and **Windows** (Rust + egui/eframe).

## Highlights

- **Ink & Phosphor Terminal UI**: Deep ink-blue canvas (`#0B1422`) with amber phosphor accent (`#FFB547`) and a cool paper-tape light theme (`#EEF2F7` / `#9A5A00`), rendered in embedded **JetBrains Mono** (plus native Windows CJK fallback on desktop).
- **Prompt-Driven Conversation Stream**: No chat bubbles—user prompts start with an amber `>` marker, while assistant outputs align with a slim status gutter (gray idle, amber streaming, red error) and a crisp blinking block cursor.
- **Multi-Provider & Three Native Protocols**:
  - Save independent provider profiles with isolated API keys, base URLs, default models, and cached model lists (presets for **OpenAI, DeepSeek, Gemini, Claude, OpenRouter, Ollama**, plus unlimited custom providers).
  - Native protocol support for **OpenAI-compatible** (`/v1/chat/completions`), **Anthropic** (`/v1/messages`), and **Google Gemini** (`streamGenerateContent?alt=sse`).
- **Adjustable Thinking Depth**: Five levels (`Auto` / `Off` / `Low` / `Medium` / `High`) mapped automatically to `reasoning_effort` (OpenAI-compat), `thinking.budget_tokens` (Anthropic, adjusting `max_tokens` and omitting conflicting `temperature`), and `thinkingConfig.thinkingBudget + includeThoughts` (Gemini), with automatic HTTP 400 fallback for non-reasoning models.
- **Speed & Token Telemetry**:
  - Live `tok/s` and elapsed timer while streaming, plus exact API `usage` (via `stream_options.include_usage` with fallback) or honest `~`-prefixed local token estimation.
  - Per-message collapsible profiler line (`tok/s`, `↑ prompt`, `↓ output`, TTFT, total latency, prompt cache hits, reasoning tokens, finish reason) and cumulative session stats (`~/stats`).
- **Terminal Markdown & Reasoning Blocks**: Collapsible reasoning sections (`reasoning_content` / `thinking_delta` / Gemini `thought`), `#`-prefixed headings, dashed rules, and boxed code blocks with one-click copy and unclosed streaming fence handling.
- **Multi-Language Support (Live Switching)**: Built-in **English**, **繁體中文**, and **简体中文** UI & error messages with automatic OS locale detection (`Follow System` by default) and instant live preview/switching in `~/config` on both Android and Windows (no restart required).

## Windows Keyboard Shortcuts

| Shortcut | Action |
| --- | --- |
| `Enter` / `Shift+Enter` | Send message / Insert newline |
| `Ctrl+N` | Start a new conversation |
| `Ctrl+K` | Open fzf-style provider & model switcher |
| `Ctrl+T` | Adjust thinking depth (`~/thinking`) |
| `Ctrl+,` | Open settings (`~/config`) |
| `Ctrl+B` | Toggle `~/sessions` sidebar |
| `Esc` | Close modal / exit settings / stop streaming |

## Project Structure

```text
.
├── core/                      # Shared pure-Kotlin JVM core for Android (models, 3-protocol clients, storage, parser)
├── app/                       # Native Android app (Kotlin + Jetpack Compose + Material 3)
├── windows/                   # Native Windows desktop app (Rust + egui/eframe + reqwest/rustls)
│   ├── Cargo.toml
│   ├── assets/                # Embedded JetBrains Mono font
│   └── src/                   # main, app, theme, client, endpoints, i18n, models, markdown, storage
└── .github/workflows/
    └── release.yml            # CI: tests + builds both Android APK and standalone Windows .exe on v* tags
```

## Build & Run

### Android

- Requirements: **JDK 17**, **Android SDK 34** (`minSdk 26` / Android 8.0+)
- Run unit tests and build Debug APK:

```bash
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

- Output APK: `app/build/outputs/apk/debug/app-debug.apk`

### Windows (Rust)

- Requirements: **Rust 1.80+** (`x86_64-pc-windows-msvc` or `x86_64-pc-windows-gnu`)
- Run unit tests and build standalone release binary:

```bash
cd windows
cargo test
cargo build --release
```

- Output executable: `windows/target/release/pocketllm.exe` (single standalone binary; data saved under `%APPDATA%\PocketLLM`).

### Releases

Prebuilt **Android APKs** and standalone **Windows x64 executables** are published on the [GitHub Releases](https://github.com/Asternent/pocket-llm-android/releases) page.

---

## 繁體中文

[English](#pocketllm) | **繁體中文**

工程師終端風格的原生跨平台 LLM 聊天客戶端，同時提供 **Android**（Kotlin + Jetpack Compose）與 **Windows**（Rust + egui/eframe）原生版本。

### 核心特色

- **Ink & Phosphor 終端視覺**：預設深墨藍底（`#0B1422`）配琥珀色強調（`#FFB547`），亦提供冷灰紙帶淺色模式（`#EEF2F7` / `#9A5A00`）；內嵌 **JetBrains Mono** 等寬字體（Windows 端自動掛載系統微軟正黑體／雅黑體作為中文後備字型）。
- **行首符號訊息流**：無對話泡泡——使用者訊息以琥珀色 `>` 開頭，AI 回覆對齊欄位並以左側細線區分狀態（閒置灰線、串流琥珀色、錯誤紅色）搭配硬切閃爍方塊游標。
- **多供應商設定檔與三種原生協議**：
  - 獨立保存多個供應商（預設含 **OpenAI、DeepSeek、Gemini、Claude、OpenRouter、Ollama**，並可自由 `+ 新增`／編輯／刪除自訂供應商），各供應商獨立保留金鑰、端點、協議與模型清單。
  - 原生支援 **OpenAI 相容**（`/v1/chat/completions`）、**Anthropic**（`/v1/messages`）與 **Gemini 原生**（`streamGenerateContent?alt=sse`）。
- **五段可調節思考深度**：提供 `自動 / 關閉 / 低 / 中 / 高`，依協議自動對應 `reasoning_effort`、`thinking.budget_tokens`（Anthropic 自動調整 `max_tokens` 並省略衝突的 `temperature`）與 `thinkingConfig.thinkingBudget + includeThoughts`（Gemini），遇到不支援思考參數的模型時自動降級重試。
- **速度與 Token 消耗詳情**：
  - 串流中於游標旁與底部狀態列即時顯示 `tok/s` 與耗時；優先解析 API 真實 `usage`（OpenAI 自動帶入 `stream_options.include_usage` 並具降級重試），未回傳時誠實標註 `~` 本機估算值。
  - 每則回覆底部提供精簡效能行，點擊展開完整明細（模型、速度、首字延遲 TTFT、總耗時、輸入／輸出／快取／思考 Token、結束原因），點擊狀態列 `Σ` 開啟工作階段統計面板（`~/stats`）。
- **推理折疊與終端 Markdown**：支援思考過程折疊卡片（`reasoning_content` / `thinking_delta` / Gemini `thought`）、保留 `#` 標題、虛線分隔線與外框程式碼區塊（單鍵複製與未閉合圍欄游標）。
- **多語言即時切換**：雙端內建 **跟隨系統（System）**、**English**、**繁體中文**、**简体中文**，自動偵測作業系統語言，並可在 `~/config` 設定頁即時預覽與切換（涵蓋介面、引導提示與 API 錯誤訊息，無需重啟）。

### Windows 快捷鍵

| 快捷鍵 | 功能 |
| --- | --- |
| `Enter` / `Shift+Enter` | 傳送訊息／換行 |
| `Ctrl+N` | 開啟新對話 |
| `Ctrl+K` | 開啟 fzf 風格供應商與模型切換面板 |
| `Ctrl+T` | 開啟思考深度面板（`~/thinking`） |
| `Ctrl+,` | 開啟設定頁（`~/config`） |
| `Ctrl+B` | 顯示／收合 `~/sessions` 側欄 |
| `Esc` | 關閉視窗／離開設定／停止生成 |

### 建置與執行

#### Android 版

- 需求環境：**JDK 17**、**Android SDK 34**（Android 8.0 / API 26 以上）
- 執行測試並編譯 Debug APK：

```bash
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

- 輸出檔案：`app/build/outputs/apk/debug/app-debug.apk`

#### Windows 版（Rust）

- 需求環境：**Rust 1.80+**（支援 `x86_64-pc-windows-msvc` 或 `x86_64-pc-windows-gnu`）
- 執行測試並編譯單檔 Release 執行檔：

```bash
cd windows
cargo test
cargo build --release
```

- 輸出檔案：`windows/target/release/pocketllm.exe`（單一獨立執行檔，設定與對話存於 `%APPDATA%\PocketLLM`，本機 Ollama 預設為 `http://localhost:11434/v1`）。

### 下載發佈版

已編譯好的 **Android APK** 與 **Windows x64 單檔執行檔** 皆發佈於 [GitHub Releases](https://github.com/Asternent/pocket-llm-android/releases)。
