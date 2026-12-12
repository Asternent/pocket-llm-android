use crate::client::{build_http_client, fetch_models, stream_chat, test_connection, StreamEvent, TokenUsage};
use crate::i18n::{strings_for, Strings};
use crate::markdown::{parse_inline, parse_markdown, InlineSpan, MarkdownBlock};
use crate::models::{
    build_conversation_title, estimate_messages_tokens, estimate_tokens, format_compact_count,
    format_duration, format_speed, mask_key, summarize_conversation, ApiProtocol, AppLanguage,
    ChatMessage, Conversation, ConversationStats, LlmSettings, MessageMetrics, MessageRole,
    ProviderConfig, ThemeMode, ThinkingEffort,
};
use crate::storage::LocalStore;
use crate::theme::{
    apply_theme, ascii_spinner_char, colors_for, draw_blinking_cursor, font_body, font_small,
    font_tiny, font_title, hairline_h, term_button, term_range_bar, term_text_action, term_token,
    TermColors,
};
use crate::endpoints::{is_local_endpoint, preview_endpoint};
use chrono::{Local, TimeZone};
use egui::{
    Align, Color32, Context, CursorIcon, Frame, Key, Layout, Margin, Modifiers, Pos2, Rect,
    RichText, Rounding, ScrollArea, Sense, Stroke, TextEdit, TopBottomPanel, Ui, Vec2,
};
use reqwest::Client;
use std::collections::{HashMap, HashSet};
use std::sync::mpsc::{self, Receiver};
use std::time::{Duration, Instant};
use tokio::runtime::Runtime;
use tokio::task::JoinHandle;
use uuid::Uuid;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ModalState {
    None,
    ModelPicker,
    ThinkingPicker,
    SessionStats,
    ConfirmClear,
}

#[derive(Debug, Clone)]
enum ConnectionStatus {
    Success(String),
    Error(String),
}

enum BgTaskResult {
    ConnectionTest {
        provider_id: String,
        result: Result<(String, Vec<String>), String>,
    },
    ModelsFetched {
        provider_id: String,
        result: Result<Vec<String>, String>,
    },
}

struct ActiveStream {
    conversation_id: String,
    message_id: String,
    history_for_api: Vec<ChatMessage>,
    settings_snapshot: LlmSettings,
    started_at: Instant,
    first_token_at: Option<Instant>,
    api_usage: Option<TokenUsage>,
    reported_model: Option<String>,
    finish_reason: Option<String>,
    rx: Receiver<StreamEvent>,
    task: JoinHandle<()>,
}

pub struct PocketLlmApp {
    rt: Runtime,
    http: Client,
    store: LocalStore,
    settings: LlmSettings,
    conversations: Vec<Conversation>,
    active_conversation_id: String,
    input_text: String,

    show_sidebar: bool,
    show_settings: bool,
    modal: ModalState,
    pending_delete_id: Option<String>,

    // Settings editor draft
    draft_settings: LlmSettings,
    draft_selected_provider_id: String,
    show_api_key: bool,
    connection_status: Option<ConnectionStatus>,
    is_testing_connection: bool,
    is_fetching_models: bool,
    models_by_provider: HashMap<String, Vec<String>>,

    // Model picker modal state
    picker_provider_id: String,
    picker_query: String,
    picker_needs_focus: bool,

    // Expansion state for reasoning & metrics blocks
    expanded_reasoning: HashSet<String>,
    expanded_metrics: HashSet<String>,

    // Async state
    active_stream: Option<ActiveStream>,
    bg_rx: Option<Receiver<BgTaskResult>>,

    // Toast notification
    notice: Option<(String, Instant)>,
    scroll_to_bottom: bool,
    last_theme: ThemeMode,
}

impl PocketLlmApp {
    pub fn new(cc: &eframe::CreationContext<'_>) -> Self {
        crate::theme::configure_fonts(&cc.egui_ctx);
        let store = LocalStore::default_app_store();
        let settings = store.load_settings();
        apply_theme(&cc.egui_ctx, settings.theme_mode);

        let mut conversations = store.load_conversations();
        if conversations.is_empty() {
            let s = strings_for(settings.language);
            conversations.push(Conversation::new(s.new_chat));
        }
        let active_id = conversations[0].id.clone();
        let active_provider_id = settings.active_provider().id.clone();

        let rt = Runtime::new().expect("Failed to initialize Tokio runtime");
        let http = build_http_client();

        Self {
            rt,
            http,
            store,
            draft_settings: settings.clone(),
            draft_selected_provider_id: active_provider_id.clone(),
            picker_provider_id: active_provider_id,
            last_theme: settings.theme_mode,
            settings,
            conversations,
            active_conversation_id: active_id,
            input_text: String::new(),
            show_sidebar: true,
            show_settings: false,
            modal: ModalState::None,
            pending_delete_id: None,
            show_api_key: false,
            connection_status: None,
            is_testing_connection: false,
            is_fetching_models: false,
            models_by_provider: HashMap::new(),
            picker_query: String::new(),
            picker_needs_focus: false,
            expanded_reasoning: HashSet::new(),
            expanded_metrics: HashSet::new(),
            active_stream: None,
            bg_rx: None,
            notice: None,
            scroll_to_bottom: false,
        }
    }

    fn set_notice(&mut self, msg: impl Into<String>) {
        self.notice = Some((msg.into(), Instant::now()));
    }

    fn active_conversation(&self) -> Option<&Conversation> {
        self.conversations
            .iter()
            .find(|c| c.id == self.active_conversation_id)
    }

    fn models_for_provider(&self, provider_id: &str) -> Vec<String> {
        if let Some(list) = self.models_by_provider.get(provider_id) {
            if !list.is_empty() {
                return list.clone();
            }
        }
        self.settings
            .providers
            .iter()
            .find(|p| p.id == provider_id)
            .map(|p| p.cached_models.clone())
            .unwrap_or_default()
    }

    fn open_settings(&mut self) {
        self.draft_settings = self.settings.clone();
        self.draft_selected_provider_id = self.settings.active_provider().id.clone();
        self.show_api_key = false;
        self.connection_status = None;
        self.modal = ModalState::None;
        self.show_settings = true;
    }

    fn open_model_picker(&mut self) {
        self.picker_provider_id = self.settings.active_provider().id.clone();
        self.picker_query.clear();
        self.picker_needs_focus = true;
        self.show_settings = false;
        self.modal = ModalState::ModelPicker;
    }

    fn start_new_conversation(&mut self) {
        self.stop_streaming();
        self.show_settings = false;
        self.modal = ModalState::None;
        if let Some(empty) = self.conversations.iter().find(|c| c.messages.is_empty()) {
            self.active_conversation_id = empty.id.clone();
            return;
        }
        let s = strings_for(self.settings.language);
        let fresh = Conversation::new(s.new_chat);
        self.active_conversation_id = fresh.id.clone();
        self.conversations.insert(0, fresh);
        self.store.save_conversations(&self.conversations);
    }

    fn select_conversation(&mut self, id: String) {
        if self.active_conversation_id == id {
            self.show_settings = false;
            return;
        }
        self.stop_streaming();
        self.active_conversation_id = id;
        self.show_settings = false;
        self.scroll_to_bottom = true;
    }

    fn delete_conversation(&mut self, id: &str) {
        if self.active_conversation_id == id {
            self.stop_streaming();
        }
        self.conversations.retain(|c| c.id != id);
        if self.conversations.is_empty() {
            let s = strings_for(self.settings.language);
            self.conversations.push(Conversation::new(s.new_chat));
        }
        if self.active_conversation_id == id {
            self.active_conversation_id = self.conversations[0].id.clone();
        }
        self.store.save_conversations(&self.conversations);
    }

    fn clear_active_conversation(&mut self) {
        self.stop_streaming();
        let s = strings_for(self.settings.language);
        if let Some(conv) = self
            .conversations
            .iter_mut()
            .find(|c| c.id == self.active_conversation_id)
        {
            conv.title = s.new_chat.to_string();
            conv.messages.clear();
            conv.updated_at_ms = chrono::Utc::now().timestamp_millis();
        }
        self.store.save_conversations(&self.conversations);
        self.set_notice(s.notice_cleared_chat);
    }

    fn send_message(&mut self, ctx: &Context, override_prompt: Option<String>) {
        if self.active_stream.is_some() {
            return;
        }
        let prompt = override_prompt
            .unwrap_or_else(|| self.input_text.clone())
            .trim()
            .to_string();
        if prompt.is_empty() {
            return;
        }
        self.input_text.clear();

        let now = chrono::Utc::now().timestamp_millis();
        let user_msg = ChatMessage::new(MessageRole::User, prompt.clone());
        let assistant_msg = ChatMessage::new(MessageRole::Assistant, "");
        let assistant_id = assistant_msg.id.clone();

        let conv_idx = self
            .conversations
            .iter()
            .position(|c| c.id == self.active_conversation_id)
            .unwrap_or(0);
        let conv = &mut self.conversations[conv_idx];
        if !conv.messages.iter().any(|m| m.role == MessageRole::User) {
            conv.title = build_conversation_title(&prompt);
        }
        conv.messages.push(user_msg);
        let history_for_api = conv.messages.clone();
        conv.messages.push(assistant_msg);
        conv.updated_at_ms = now;
        let conv_id = conv.id.clone();

        self.conversations
            .sort_by(|a, b| b.updated_at_ms.cmp(&a.updated_at_ms));
        self.store.save_conversations(&self.conversations);
        self.scroll_to_bottom = true;

        self.launch_stream(ctx, conv_id, assistant_id, history_for_api);
    }

    fn regenerate_last(&mut self, ctx: &Context) {
        if self.active_stream.is_some() {
            return;
        }
        let Some(conv_idx) = self
            .conversations
            .iter()
            .position(|c| c.id == self.active_conversation_id)
        else {
            return;
        };
        let Some(last_user) = self.conversations[conv_idx]
            .messages
            .iter()
            .rposition(|m| m.role == MessageRole::User)
        else {
            return;
        };

        let conv = &mut self.conversations[conv_idx];
        conv.messages.truncate(last_user + 1);
        let history_for_api = conv.messages.clone();
        let assistant_msg = ChatMessage::new(MessageRole::Assistant, "");
        let assistant_id = assistant_msg.id.clone();
        conv.messages.push(assistant_msg);
        conv.updated_at_ms = chrono::Utc::now().timestamp_millis();
        let conv_id = conv.id.clone();

        self.store.save_conversations(&self.conversations);
        self.scroll_to_bottom = true;
        self.launch_stream(ctx, conv_id, assistant_id, history_for_api);
    }

    fn launch_stream(
        &mut self,
        ctx: &Context,
        conversation_id: String,
        message_id: String,
        history_for_api: Vec<ChatMessage>,
    ) {
        let (tx, rx) = mpsc::channel();
        let http = self.http.clone();
        let settings_snapshot = self.settings.clone();
        let settings_for_task = settings_snapshot.clone();
        let history_for_task = history_for_api.clone();
        let egui_ctx = ctx.clone();

        let task = self.rt.spawn(async move {
            stream_chat(&http, &settings_for_task, &history_for_task, |ev| {
                let _ = tx.send(ev);
                egui_ctx.request_repaint();
            })
            .await;
            egui_ctx.request_repaint();
        });

        self.active_stream = Some(ActiveStream {
            conversation_id,
            message_id,
            history_for_api,
            settings_snapshot,
            started_at: Instant::now(),
            first_token_at: None,
            api_usage: None,
            reported_model: None,
            finish_reason: None,
            rx,
            task,
        });
    }

    fn stop_streaming(&mut self) {
        if let Some(stream) = self.active_stream.take() {
            stream.task.abort();
            self.finalize_stream(stream, Some("cancelled".to_string()), None);
        }
    }

    fn poll_async(&mut self, ctx: &Context) {
        // Poll active streaming response
        let mut finished: Option<(Option<String>, Option<String>)> = None;
        if let Some(stream) = &mut self.active_stream {
            let mut got_delta = false;
            while let Ok(ev) = stream.rx.try_recv() {
                match ev {
                    StreamEvent::Content(text) => {
                        if stream.first_token_at.is_none() {
                            stream.first_token_at = Some(Instant::now());
                        }
                        if let Some(msg) = find_message_mut(
                            &mut self.conversations,
                            &stream.conversation_id,
                            &stream.message_id,
                        ) {
                            msg.content.push_str(&text);
                        }
                        got_delta = true;
                    }
                    StreamEvent::Reasoning(text) => {
                        if stream.first_token_at.is_none() {
                            stream.first_token_at = Some(Instant::now());
                        }
                        if let Some(msg) = find_message_mut(
                            &mut self.conversations,
                            &stream.conversation_id,
                            &stream.message_id,
                        ) {
                            msg.reasoning.push_str(&text);
                        }
                        got_delta = true;
                    }
                    StreamEvent::Meta {
                        model,
                        finish_reason,
                    } => {
                        if model.is_some() {
                            stream.reported_model = model;
                        }
                        if finish_reason.is_some() {
                            stream.finish_reason = finish_reason;
                        }
                    }
                    StreamEvent::Usage(u) => {
                        stream.api_usage = Some(u);
                    }
                    StreamEvent::Done => {
                        finished = Some((None, None));
                        break;
                    }
                    StreamEvent::Error(err) => {
                        finished = Some((Some("error".to_string()), Some(err)));
                        break;
                    }
                }
            }
            if got_delta {
                self.scroll_to_bottom = true;
            }
            ctx.request_repaint_after(Duration::from_millis(120));
        }

        if let Some((override_reason, err_text)) = finished {
            if let Some(stream) = self.active_stream.take() {
                self.finalize_stream(stream, override_reason, err_text);
            }
        }

        // Poll background test/models fetch
        let mut bg_done = false;
        if let Some(rx) = &self.bg_rx {
            if let Ok(result) = rx.try_recv() {
                bg_done = true;
                match result {
                    BgTaskResult::ConnectionTest {
                        provider_id,
                        result,
                    } => {
                        self.is_testing_connection = false;
                        match result {
                            Ok((summary, models)) => {
                                if !models.is_empty() {
                                    self.cache_models(&provider_id, models);
                                }
                                self.connection_status = Some(ConnectionStatus::Success(summary));
                            }
                            Err(err) => {
                                self.connection_status = Some(ConnectionStatus::Error(err));
                            }
                        }
                    }
                    BgTaskResult::ModelsFetched {
                        provider_id,
                        result,
                    } => {
                        self.is_fetching_models = false;
                        let lang = if self.show_settings {
                            self.draft_settings.language
                        } else {
                            self.settings.language
                        };
                        let s = strings_for(lang);
                        match result {
                            Ok(models) => {
                                if models.is_empty() {
                                    self.connection_status = Some(ConnectionStatus::Error(
                                        s.err_no_models_returned.to_string(),
                                    ));
                                } else {
                                    let count = models.len();
                                    self.cache_models(&provider_id, models);
                                    let msg = s.loaded_models(count);
                                    self.connection_status =
                                        Some(ConnectionStatus::Success(msg.clone()));
                                    self.set_notice(msg);
                                }
                            }
                            Err(err) => {
                                self.connection_status = Some(ConnectionStatus::Error(err.clone()));
                                self.set_notice(err);
                            }
                        }
                    }
                }
            } else {
                ctx.request_repaint_after(Duration::from_millis(110));
            }
        }
        if bg_done {
            self.bg_rx = None;
        }

        // Expire toast notice
        if let Some((_, at)) = &self.notice {
            if at.elapsed() > Duration::from_secs(3) {
                self.notice = None;
            } else {
                ctx.request_repaint_after(Duration::from_millis(250));
            }
        }
    }

    fn finalize_stream(
        &mut self,
        stream: ActiveStream,
        override_reason: Option<String>,
        err_text: Option<String>,
    ) {
        let duration_ms = stream.started_at.elapsed().as_millis().max(1) as u64;
        let ttft_ms = stream
            .first_token_at
            .map(|t| t.duration_since(stream.started_at).as_millis().max(1) as u64);

        let Some(conv) = self
            .conversations
            .iter_mut()
            .find(|c| c.id == stream.conversation_id)
        else {
            return;
        };
        let Some(pos) = conv.messages.iter().position(|m| m.id == stream.message_id) else {
            return;
        };

        let s = strings_for(stream.settings_snapshot.language);
        let is_empty = conv.messages[pos].content.is_empty() && conv.messages[pos].reasoning.is_empty();

        if let Some(err) = err_text {
            if is_empty {
                conv.messages[pos].content = err;
                conv.messages[pos].is_error = true;
            } else {
                conv.messages[pos]
                    .content
                    .push_str(&format!("\n\n[{}: {err}]", s.err_interrupted_prefix));
                conv.messages[pos].metrics = Some(build_metrics(
                    &stream,
                    &conv.messages[pos],
                    duration_ms,
                    ttft_ms,
                    override_reason,
                ));
            }
        } else if override_reason.as_deref() == Some("cancelled") && is_empty {
            conv.messages.remove(pos);
        } else if is_empty {
            conv.messages[pos].content = s.err_empty_response.to_string();
            conv.messages[pos].is_error = true;
        } else {
            conv.messages[pos].metrics = Some(build_metrics(
                &stream,
                &conv.messages[pos],
                duration_ms,
                ttft_ms,
                override_reason,
            ));
        }

        conv.updated_at_ms = chrono::Utc::now().timestamp_millis();
        self.store.save_conversations(&self.conversations);
    }

    fn cache_models(&mut self, provider_id: &str, models: Vec<String>) {
        self.models_by_provider
            .insert(provider_id.to_string(), models.clone());
        if let Some(p) = self
            .settings
            .providers
            .iter_mut()
            .find(|p| p.id == provider_id)
        {
            p.cached_models = models.clone();
            self.store.save_settings(&self.settings);
        }
        if let Some(p) = self
            .draft_settings
            .providers
            .iter_mut()
            .find(|p| p.id == provider_id)
        {
            p.cached_models = models;
        }
    }

    fn start_test_connection(&mut self, ctx: &Context, draft: LlmSettings) {
        if self.is_testing_connection {
            return;
        }
        self.is_testing_connection = true;
        self.connection_status = None;
        let provider_id = draft.active_provider().id.clone();
        let http = self.http.clone();
        let egui_ctx = ctx.clone();
        let (tx, rx) = mpsc::channel();
        self.bg_rx = Some(rx);
        self.rt.spawn(async move {
            let res = test_connection(&http, &draft).await;
            let _ = tx.send(BgTaskResult::ConnectionTest {
                provider_id,
                result: res,
            });
            egui_ctx.request_repaint();
        });
    }

    fn start_fetch_models(&mut self, ctx: &Context, draft: LlmSettings) {
        if self.is_fetching_models {
            return;
        }
        self.is_fetching_models = true;
        let provider_id = draft.active_provider().id.clone();
        let http = self.http.clone();
        let egui_ctx = ctx.clone();
        let (tx, rx) = mpsc::channel();
        self.bg_rx = Some(rx);
        self.rt.spawn(async move {
            let res = fetch_models(&http, &draft).await;
            let _ = tx.send(BgTaskResult::ModelsFetched {
                provider_id,
                result: res,
            });
            egui_ctx.request_repaint();
        });
    }

    fn handle_shortcuts(&mut self, ctx: &Context) {
        let mut actions = (false, false, false, false, false, false);
        ctx.input_mut(|i| {
            if i.consume_key(Modifiers::NONE, Key::Escape) {
                actions.0 = true;
            }
            if i.consume_key(Modifiers::COMMAND, Key::N) {
                actions.1 = true;
            }
            if i.consume_key(Modifiers::COMMAND, Key::K) {
                actions.2 = true;
            }
            if i.consume_key(Modifiers::COMMAND, Key::T) {
                actions.3 = true;
            }
            if i.consume_key(Modifiers::COMMAND, Key::Comma) {
                actions.4 = true;
            }
            if i.consume_key(Modifiers::COMMAND, Key::B) {
                actions.5 = true;
            }
        });

        if actions.0 {
            if self.pending_delete_id.is_some() {
                self.pending_delete_id = None;
            } else if self.modal != ModalState::None {
                self.modal = ModalState::None;
            } else if self.show_settings {
                self.show_settings = false;
            } else if self.active_stream.is_some() {
                self.stop_streaming();
            }
        }
        if actions.1 {
            self.start_new_conversation();
        }
        if actions.2 {
            if self.modal == ModalState::ModelPicker {
                self.modal = ModalState::None;
            } else {
                self.open_model_picker();
            }
        }
        if actions.3 {
            if self.modal == ModalState::ThinkingPicker {
                self.modal = ModalState::None;
            } else {
                self.show_settings = false;
                self.modal = ModalState::ThinkingPicker;
            }
        }
        if actions.4 {
            if self.show_settings {
                self.show_settings = false;
            } else {
                self.open_settings();
            }
        }
        if actions.5 {
            self.show_sidebar = !self.show_sidebar;
        }
    }

    fn render_sidebar(&mut self, ctx: &Context, c: TermColors, s: &'static Strings) {
        egui::SidePanel::left("sessions_sidebar")
            .resizable(false)
            .exact_width(256.0)
            .frame(Frame::none().fill(c.bar).stroke(Stroke::new(1.0_f32, c.line)))
            .show(ctx, |ui| {
                ui.spacing_mut().item_spacing = Vec2::ZERO;

                // Header: ~/sessions
                Frame::none()
                    .inner_margin(Margin::symmetric(14.0, 12.0))
                    .show(ui, |ui| {
                        ui.horizontal(|ui| {
                            ui.label(
                                RichText::new("~/").font(font_title()).color(c.faint),
                            );
                            ui.label(
                                RichText::new("sessions").font(font_title()).color(c.text),
                            );
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                let count = self
                                    .conversations
                                    .iter()
                                    .filter(|conv| !conv.messages.is_empty())
                                    .count();
                                ui.label(
                                    RichText::new(count.to_string())
                                        .font(font_tiny())
                                        .color(c.dim),
                                );
                            });
                        });
                    });
                hairline_h(ui, c);

                // + New chat
                let (new_rect, new_resp) = ui.allocate_exact_size(
                    Vec2::new(ui.available_width(), 40.0),
                    Sense::click(),
                );
                if new_resp.hovered() {
                    ui.painter().rect_filled(new_rect, Rounding::ZERO, c.raised);
                }
                ui.painter().text(
                    Pos2::new(new_rect.left() + 14.0, new_rect.center().y),
                    egui::Align2::LEFT_CENTER,
                    format!("+  {}", s.new_chat),
                    font_body(),
                    c.accent,
                );
                ui.painter().text(
                    Pos2::new(new_rect.right() - 14.0, new_rect.center().y),
                    egui::Align2::RIGHT_CENTER,
                    "Ctrl+N",
                    font_tiny(),
                    c.faint,
                );
                if new_resp.on_hover_cursor(CursorIcon::PointingHand).clicked() {
                    self.start_new_conversation();
                }
                hairline_h(ui, c);

                // Bottom footer: ~/config
                let footer_h = 44.0;
                let list_h = (ui.available_height() - footer_h - 1.0).max(80.0);

                let mut select_id: Option<String> = None;
                let mut delete_id: Option<String> = None;
                let total_convs = self.conversations.len();

                ScrollArea::vertical()
                    .id_salt("sidebar_scroll")
                    .max_height(list_h)
                    .auto_shrink([false, false])
                    .show(ui, |ui| {
                        ui.spacing_mut().item_spacing = Vec2::ZERO;
                        for conv in &self.conversations {
                            let selected =
                                !self.show_settings && conv.id == self.active_conversation_id;
                            let (row_rect, row_resp) = ui.allocate_exact_size(
                                Vec2::new(ui.available_width(), 50.0),
                                Sense::click(),
                            );
                            if selected || row_resp.hovered() {
                                ui.painter().rect_filled(row_rect, Rounding::ZERO, c.raised);
                            }
                            if selected {
                                ui.painter().rect_filled(
                                    Rect::from_min_size(
                                        row_rect.min,
                                        Vec2::new(3.0, row_rect.height()),
                                    ),
                                    Rounding::ZERO,
                                    c.accent,
                                );
                            }

                            let show_del = total_convs > 1 || !conv.messages.is_empty();
                            let title_right = if show_del {
                                row_rect.right() - 32.0
                            } else {
                                row_rect.right() - 12.0
                            };

                            let conv_title = s.display_title(&conv.title, conv.messages.is_empty());
                            let title_text = truncate_chars(conv_title, 20);
                            ui.painter().text(
                                Pos2::new(row_rect.left() + 14.0, row_rect.top() + 16.0),
                                egui::Align2::LEFT_CENTER,
                                title_text,
                                font_small(),
                                c.text,
                            );

                            let ts = format_mmdd_hhmm(conv.updated_at_ms);
                            let tok_suffix = summarize_conversation(conv)
                                .map(|st| {
                                    let est = if st.has_estimated { "~" } else { "" };
                                    format!("  Σ {est}{}", format_compact_count(st.total_tokens))
                                })
                                .unwrap_or_default();
                            let meta = format!(
                                "{ts}  {}{tok_suffix}",
                                s.messages_count(conv.messages.len())
                            );
                            ui.painter().text(
                                Pos2::new(row_rect.left() + 14.0, row_rect.top() + 34.0),
                                egui::Align2::LEFT_CENTER,
                                meta,
                                font_tiny(),
                                c.dim,
                            );

                            let mut del_clicked = false;
                            if show_del {
                                let del_rect = Rect::from_min_size(
                                    Pos2::new(title_right + 2.0, row_rect.top() + 9.0),
                                    Vec2::new(26.0, 32.0),
                                );
                                let del_resp = ui.interact(
                                    del_rect,
                                    ui.id().with(("del_conv", &conv.id)),
                                    Sense::click(),
                                );
                                let del_col = if del_resp.hovered() {
                                    c.danger
                                } else {
                                    c.faint
                                };
                                ui.painter().text(
                                    del_rect.center(),
                                    egui::Align2::CENTER_CENTER,
                                    "×",
                                    font_title(),
                                    del_col,
                                );
                                if del_resp.on_hover_cursor(CursorIcon::PointingHand).clicked() {
                                    del_clicked = true;
                                    delete_id = Some(conv.id.clone());
                                }
                            }

                            if !del_clicked
                                && row_resp.on_hover_cursor(CursorIcon::PointingHand).clicked()
                            {
                                select_id = Some(conv.id.clone());
                            }
                        }
                    });

                if let Some(id) = select_id {
                    self.select_conversation(id);
                }
                if let Some(id) = delete_id {
                    self.pending_delete_id = Some(id);
                }

                // Push footer to bottom
                let remaining = (ui.available_height() - footer_h - 1.0).max(0.0);
                if remaining > 0.0 {
                    ui.add_space(remaining);
                }
                hairline_h(ui, c);

                let (cfg_rect, cfg_resp) = ui.allocate_exact_size(
                    Vec2::new(ui.available_width(), footer_h),
                    Sense::click(),
                );
                if self.show_settings || cfg_resp.hovered() {
                    ui.painter().rect_filled(cfg_rect, Rounding::ZERO, c.raised);
                }
                let cfg_col = if self.show_settings { c.accent } else { c.text };
                ui.painter().text(
                    Pos2::new(cfg_rect.left() + 14.0, cfg_rect.center().y),
                    egui::Align2::LEFT_CENTER,
                    format!("⚙  {}", s.provider_and_settings),
                    font_small(),
                    cfg_col,
                );
                ui.painter().text(
                    Pos2::new(cfg_rect.right() - 14.0, cfg_rect.center().y),
                    egui::Align2::RIGHT_CENTER,
                    "Ctrl+,",
                    font_tiny(),
                    c.faint,
                );
                if cfg_resp.on_hover_cursor(CursorIcon::PointingHand).clicked() {
                    if self.show_settings {
                        self.show_settings = false;
                    } else {
                        self.open_settings();
                    }
                }
            });
    }

    fn render_chat_main(&mut self, ctx: &Context, c: TermColors, s: &'static Strings) {
        let active_conv = self.active_conversation().cloned();
        let title = active_conv
            .as_ref()
            .map(|x| s.display_title(&x.title, x.messages.is_empty()).to_string())
            .unwrap_or_else(|| s.new_chat.to_string());
        let messages = active_conv
            .as_ref()
            .map(|x| x.messages.clone())
            .unwrap_or_default();
        let session_stats = active_conv.as_ref().and_then(summarize_conversation);
        let is_streaming = self.active_stream.is_some();
        let streaming_msg_id = self.active_stream.as_ref().map(|s| s.message_id.clone());

        // Top bar
        TopBottomPanel::top("chat_top_bar")
            .exact_height(46.0)
            .frame(Frame::none().fill(c.bg))
            .show(ctx, |ui| {
                ui.spacing_mut().item_spacing = Vec2::new(4.0, 0.0);
                Frame::none()
                    .inner_margin(Margin::symmetric(12.0, 8.0))
                    .show(ui, |ui| {
                        ui.horizontal(|ui| {
                            if term_text_action(
                                ui,
                                if self.show_sidebar {
                                    s.collapse_sidebar
                                } else {
                                    s.show_sidebar
                                },
                                c.dim,
                                true,
                                c,
                            )
                            .clicked()
                            {
                                self.show_sidebar = !self.show_sidebar;
                            }
                            ui.add_space(6.0);
                            ui.label(RichText::new("~/").font(font_title()).color(c.faint));
                            ui.label(
                                RichText::new(truncate_chars(&title, 42))
                                    .font(font_title())
                                    .color(c.text),
                            );

                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                if term_text_action(ui, s.settings, c.dim, true, c).clicked() {
                                    self.open_settings();
                                }
                                if term_text_action(ui, s.plus_new_chat, c.accent, true, c)
                                    .clicked()
                                {
                                    self.start_new_conversation();
                                }
                                if !messages.is_empty()
                                    && term_text_action(ui, s.clear, c.dim, true, c).clicked()
                                {
                                    self.modal = ModalState::ConfirmClear;
                                }
                                if session_stats.is_some()
                                    && term_text_action(ui, s.stats, c.dim, true, c).clicked()
                                {
                                    self.modal = ModalState::SessionStats;
                                }
                            });
                        });
                    });
                hairline_h(ui, c);
            });

        // Bottom: StatusLine + Composer
        let mut send_triggered = false;
        let mut stop_triggered = false;

        TopBottomPanel::bottom("chat_bottom_bar")
            .frame(Frame::none().fill(c.bg))
            .show(ctx, |ui| {
                ui.spacing_mut().item_spacing = Vec2::ZERO;
                hairline_h(ui, c);

                // vim/tmux StatusLine
                Frame::none().fill(c.bar).show(ui, |ui| {
                    ui.set_min_height(30.0);
                    ui.horizontal(|ui| {
                        let is_err = messages.last().map(|m| m.is_error).unwrap_or(false);
                        let (mode_lbl, mode_bg, mode_fg) = if is_streaming {
                            (s.mode_streaming, c.accent, c.on_accent)
                        } else if is_err {
                            (s.mode_error, c.danger, c.bg)
                        } else {
                            (s.mode_idle, c.raised, c.text)
                        };

                        Frame::none()
                            .fill(mode_bg)
                            .inner_margin(Margin::symmetric(12.0, 6.0))
                            .show(ui, |ui| {
                                ui.label(
                                    RichText::new(mode_lbl).font(font_tiny()).color(mode_fg),
                                );
                            });

                        ui.add_space(6.0);
                        let provider = self.settings.active_provider();
                        let model_label = format!(
                            "{}/{} ▾",
                            provider.name,
                            if provider.model.trim().is_empty() {
                                s.unset_model
                            } else {
                                provider.model.trim()
                            }
                        );
                        let model_resp = ui
                            .add(
                                egui::Label::new(
                                    RichText::new(model_label).font(font_tiny()).color(c.text),
                                )
                                .sense(Sense::click()),
                            )
                            .on_hover_cursor(CursorIcon::PointingHand);
                        if model_resp.clicked() {
                            self.open_model_picker();
                        }

                        ui.add_space(12.0);
                        let effort = self.settings.thinking_effort;
                        let think_col = if effort.is_active() { c.accent } else { c.dim };
                        let think_resp = ui
                            .add(
                                egui::Label::new(
                                    RichText::new(format!(
                                        "{}:{}",
                                        s.thinking_prefix,
                                        s.thinking_short_label(effort)
                                    ))
                                    .font(font_tiny())
                                    .color(think_col),
                                )
                                .sense(Sense::click()),
                            )
                            .on_hover_cursor(CursorIcon::PointingHand);
                        if think_resp.clicked() {
                            self.modal = ModalState::ThinkingPicker;
                        }

                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            ui.add_space(12.0);
                            if is_streaming && self.settings.show_metrics {
                                if let Some(stream) = &self.active_stream {
                                    let elapsed = stream.started_at.elapsed().as_millis() as u64;
                                    ui.label(
                                        RichText::new(format_duration(elapsed))
                                            .font(font_tiny())
                                            .color(c.dim),
                                    );
                                    ui.add_space(8.0);
                                    let live_spd = self.compute_live_speed(stream, &messages);
                                    let spd_txt = live_spd
                                        .map(|sp| format_speed(sp, true))
                                        .unwrap_or_else(|| s.waiting_first_token.to_string());
                                    ui.label(
                                        RichText::new(spd_txt)
                                            .font(font_tiny())
                                            .color(if live_spd.is_some() {
                                                c.accent
                                            } else {
                                                c.dim
                                            }),
                                    );
                                }
                            } else if self.settings.show_metrics {
                                if let Some(st) = &session_stats {
                                    let est = if st.has_estimated { "~" } else { "" };
                                    let stats_resp = ui
                                        .add(
                                            egui::Label::new(
                                                RichText::new(format!(
                                                    "Σ {est}{}",
                                                    format_compact_count(st.total_tokens)
                                                ))
                                                .font(font_tiny())
                                                .color(c.accent),
                                            )
                                            .sense(Sense::click()),
                                        )
                                        .on_hover_cursor(CursorIcon::PointingHand);
                                    if stats_resp.clicked() {
                                        self.modal = ModalState::SessionStats;
                                    }
                                    if let Some(avg) = st.average_tok_per_sec {
                                        ui.add_space(8.0);
                                        ui.label(
                                            RichText::new(format_speed(avg, st.has_estimated))
                                                .font(font_tiny())
                                                .color(c.dim),
                                        );
                                    }
                                }
                            }
                            ui.add_space(12.0);
                            ui.label(
                                RichText::new(format!(
                                    "t={:.1}  {}",
                                    self.settings.temperature,
                                    if self.settings.stream_responses {
                                        s.mode_stream
                                    } else {
                                        s.mode_once
                                    }
                                ))
                                .font(font_tiny())
                                .color(c.faint),
                            );
                        });
                    });
                });

                // Composer
                Frame::none()
                    .fill(c.bg)
                    .inner_margin(Margin::symmetric(24.0, 10.0))
                    .show(ui, |ui| {
                        let max_w = ui.available_width().min(860.0);
                        let side_pad = ((ui.available_width() - max_w) * 0.5).max(0.0);
                        ui.horizontal(|ui| {
                            ui.add_space(side_pad);
                            ui.allocate_ui_with_layout(
                                Vec2::new(max_w, 0.0),
                                Layout::left_to_right(Align::BOTTOM),
                                |ui| {
                                    ui.add_space(2.0);
                                    ui.label(
                                        RichText::new(">")
                                            .font(font_title())
                                            .color(if is_streaming { c.faint } else { c.accent }),
                                    );
                                    ui.add_space(8.0);

                                    let input_w = (max_w - 118.0).max(160.0);
                                    let hint = if is_streaming {
                                        s.input_streaming_placeholder
                                    } else {
                                        s.input_placeholder
                                    };

                                    // Intercept plain Enter before TextEdit consumes it
                                    let enter_send = ui.input_mut(|i| {
                                        !is_streaming
                                            && !i.modifiers.shift
                                            && !i.modifiers.ctrl
                                            && !i.modifiers.alt
                                            && i.key_pressed(Key::Enter)
                                    });

                                    let edit_resp = ui.add_sized(
                                        Vec2::new(input_w, 38.0),
                                        TextEdit::multiline(&mut self.input_text)
                                            .font(font_body())
                                            .text_color(c.text)
                                            .hint_text(RichText::new(hint).color(c.dim))
                                            .frame(false)
                                            .desired_rows(2)
                                            .interactive(!is_streaming),
                                    );

                                    if enter_send && edit_resp.has_focus() {
                                        // Strip trailing newline added by Enter
                                        if self.input_text.ends_with('\n') {
                                            self.input_text.pop();
                                        }
                                        if !self.input_text.trim().is_empty() {
                                            send_triggered = true;
                                        }
                                    }

                                    ui.add_space(8.0);
                                    if is_streaming {
                                        if term_button(ui, s.stop_btn, false, true, 84.0, c)
                                            .clicked()
                                        {
                                            stop_triggered = true;
                                        }
                                    } else {
                                        let can_send = !self.input_text.trim().is_empty();
                                        if term_button(ui, s.send_btn, true, can_send, 84.0, c)
                                            .clicked()
                                        {
                                            send_triggered = true;
                                        }
                                    }
                                },
                            );
                        });
                    });
            });

        if send_triggered {
            self.send_message(ctx, None);
        }
        if stop_triggered {
            self.stop_streaming();
        }

        // Center pane: BootScreen or Message stream
        egui::CentralPanel::default()
            .frame(Frame::none().fill(c.bg))
            .show(ctx, |ui| {
                let mut starter_prompt: Option<String> = None;
                let mut switch_provider_id: Option<String> = None;
                let mut open_settings_clicked = false;
                let mut copy_text_req: Option<String> = None;
                let mut regenerate_clicked = false;

                if messages.is_empty() {
                    ScrollArea::vertical()
                        .id_salt("boot_scroll")
                        .auto_shrink([false, false])
                        .show(ui, |ui| {
                            self.render_boot_screen(
                                ui,
                                c,
                                s,
                                &mut switch_provider_id,
                                &mut open_settings_clicked,
                                &mut starter_prompt,
                            );
                        });
                } else {
                    let live_snap = self.active_stream.as_ref().map(|st| {
                        let elapsed = st.started_at.elapsed().as_millis() as u64;
                        let spd = self.compute_live_speed(st, &messages);
                        let est_out = messages
                            .iter()
                            .find(|m| m.id == st.message_id)
                            .map(|m| estimate_tokens(&m.content) + estimate_tokens(&m.reasoning))
                            .unwrap_or(0);
                        (elapsed, spd, est_out)
                    });

                    ScrollArea::vertical()
                        .id_salt("messages_scroll")
                        .auto_shrink([false, false])
                        .stick_to_bottom(true)
                        .show(ui, |ui| {
                            let avail = ui.available_width();
                            let col_w = (avail - 48.0).clamp(320.0, 860.0);
                            let side_pad = ((avail - col_w) * 0.5).max(16.0);

                            Frame::none()
                                .inner_margin(Margin {
                                    left: side_pad,
                                    right: side_pad,
                                    top: 20.0,
                                    bottom: 24.0,
                                })
                                .show(ui, |ui| {
                                    ui.set_width(col_w);
                                    for (idx, msg) in messages.iter().enumerate() {
                                        let is_last = idx + 1 == messages.len();
                                        let streaming_this = streaming_msg_id
                                            .as_deref()
                                            .map(|sid| sid == msg.id)
                                            .unwrap_or(false);

                                        self.render_message_item(
                                            ui,
                                            msg,
                                            streaming_this,
                                            is_last && !is_streaming,
                                            if streaming_this { live_snap } else { None },
                                            c,
                                            s,
                                            &mut copy_text_req,
                                            &mut regenerate_clicked,
                                        );
                                        ui.add_space(18.0);
                                    }
                                    if self.scroll_to_bottom {
                                        ui.scroll_to_cursor(Some(Align::BOTTOM));
                                        self.scroll_to_bottom = false;
                                    }
                                });
                        });
                }

                // Floating toast notice
                if let Some((notice_text, _)) = &self.notice {
                    let rect = ui.max_rect();
                    let toast_pos = Pos2::new(rect.center().x, rect.bottom() - 28.0);
                    let text = format!("› {notice_text}");
                    let galley = ui.painter().layout_no_wrap(text, font_small(), c.text);
                    let box_rect = Rect::from_center_size(
                        toast_pos,
                        galley.size() + Vec2::new(24.0, 14.0),
                    );
                    ui.painter().rect(
                        box_rect,
                        Rounding::same(3.0),
                        c.raised,
                        Stroke::new(1.0_f32, c.line),
                    );
                    ui.painter().galley(
                        Pos2::new(box_rect.left() + 12.0, box_rect.top() + 7.0),
                        galley,
                        c.text,
                    );
                }

                if let Some(pid) = switch_provider_id {
                    self.settings.active_provider_id = pid;
                    self.store.save_settings(&self.settings);
                    let p = self.settings.active_provider();
                    self.set_notice(s.switched_notice(&p.name, &p.model));
                }
                if open_settings_clicked {
                    self.open_settings();
                }
                if let Some(prompt) = starter_prompt {
                    self.send_message(ctx, Some(prompt));
                }
                if let Some(text) = copy_text_req {
                    ctx.copy_text(text);
                    self.set_notice(s.copied_to_clipboard);
                }
                if regenerate_clicked {
                    self.regenerate_last(ctx);
                }
            });
    }

    fn render_boot_screen(
        &self,
        ui: &mut Ui,
        c: TermColors,
        s: &'static Strings,
        switch_provider: &mut Option<String>,
        open_settings: &mut bool,
        starter: &mut Option<String>,
    ) {
        let avail = ui.available_width();
        let col_w = (avail - 48.0).clamp(320.0, 720.0);
        let pad = ((avail - col_w) * 0.5).max(16.0);
        let provider = self.settings.active_provider();
        let is_local = is_local_endpoint(&provider.base_url);
        let endpoint = provider
            .base_url
            .trim_start_matches("https://")
            .trim_start_matches("http://");
        let endpoint_display = if endpoint.is_empty() {
            s.unset
        } else {
            endpoint
        };
        let key_display = if !provider.api_key.trim().is_empty() {
            mask_key(&provider.api_key)
        } else if is_local {
            s.not_required_local.to_string()
        } else {
            s.unset.to_string()
        };

        Frame::none()
            .inner_margin(Margin {
                left: pad,
                right: pad,
                top: 32.0,
                bottom: 24.0,
            })
            .show(ui, |ui| {
                ui.set_width(col_w);
                ui.label(
                    RichText::new("pocketllm 1.1.0  [windows / rust]")
                        .font(font_title())
                        .color(c.text),
                );
                ui.add_space(2.0);
                ui.label(
                    RichText::new(s.app_subtitle)
                        .font(font_small())
                        .color(c.dim),
                );

                ui.add_space(20.0);
                config_kv_line(
                    ui,
                    "provider",
                    &format!("{} ({})", provider.name, s.protocol_label(provider.protocol)),
                    false,
                    c,
                );
                config_kv_line(
                    ui,
                    "endpoint",
                    endpoint_display,
                    provider.base_url.trim().is_empty(),
                    c,
                );
                config_kv_line(
                    ui,
                    "model",
                    if provider.model.trim().is_empty() {
                        s.unset
                    } else {
                        provider.model.trim()
                    },
                    provider.model.trim().is_empty(),
                    c,
                );
                config_kv_line(
                    ui,
                    "api key",
                    &key_display,
                    provider.api_key.trim().is_empty() && !is_local,
                    c,
                );
                config_kv_line(
                    ui,
                    "stream",
                    if self.settings.stream_responses {
                        s.on
                    } else {
                        s.off
                    },
                    false,
                    c,
                );
                config_kv_line(
                    ui,
                    "temp",
                    &format!("{:.1}", self.settings.temperature),
                    false,
                    c,
                );
                config_kv_line(
                    ui,
                    "thinking",
                    s.thinking_label(self.settings.thinking_effort),
                    false,
                    c,
                );

                if self.settings.providers.len() > 1 {
                    ui.add_space(18.0);
                    ui.label(RichText::new(s.section_providers).font(font_small()).color(c.dim));
                    ui.add_space(8.0);
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = Vec2::new(8.0, 8.0);
                        for p in &self.settings.providers {
                            let label = if p.is_ready() {
                                format!("{} •", p.name)
                            } else {
                                p.name.clone()
                            };
                            if term_token(ui, &label, p.id == provider.id, c).clicked() {
                                *switch_provider = Some(p.id.clone());
                            }
                        }
                    });
                }

                ui.add_space(22.0);
                if !provider.is_ready() {
                    ui.horizontal_wrapped(|ui| {
                        ui.label(RichText::new("! ").font(font_small()).color(c.danger));
                        ui.label(
                            RichText::new(s.provider_setup_warning(&provider.name))
                                .font(font_small())
                                .color(c.text),
                        );
                    });
                    ui.add_space(14.0);
                    if term_button(ui, s.configure_connection_shortcut, true, true, 210.0, c)
                        .clicked()
                    {
                        *open_settings = true;
                    }
                } else {
                    ui.label(RichText::new(s.section_try_asking).font(font_small()).color(c.dim));
                    ui.add_space(6.0);
                    for prompt in s.starters {
                        let resp = ui
                            .horizontal(|ui| {
                                ui.label(RichText::new("$ ").font(font_body()).color(c.accent));
                                ui.add(
                                    egui::Label::new(
                                        RichText::new(prompt).font(font_body()).color(c.text),
                                    )
                                    .sense(Sense::click()),
                                )
                            })
                            .inner
                            .on_hover_cursor(CursorIcon::PointingHand);
                        if resp.clicked() {
                            *starter = Some(prompt.to_string());
                        }
                        ui.add_space(8.0);
                    }
                }

                ui.add_space(20.0);
                hairline_h(ui, c);
                ui.add_space(10.0);
                ui.label(
                    RichText::new(s.shortcuts_legend)
                        .font(font_tiny())
                        .color(c.faint),
                );
            });
    }

    #[allow(clippy::too_many_arguments)]
    fn render_message_item(
        &mut self,
        ui: &mut Ui,
        msg: &ChatMessage,
        is_streaming: bool,
        can_regenerate: bool,
        live_snap: Option<(u64, Option<f32>, u32)>,
        c: TermColors,
        s: &'static Strings,
        copy_out: &mut Option<String>,
        regen_out: &mut bool,
    ) {
        match msg.role {
            MessageRole::User => {
                ui.horizontal_top(|ui| {
                    ui.label(RichText::new("> ").font(font_body()).color(c.accent));
                    ui.vertical(|ui| {
                        ui.horizontal_top(|ui| {
                            ui.set_width((ui.available_width() - 56.0).max(100.0));
                            ui.label(
                                RichText::new(&msg.content).font(font_body()).color(c.text),
                            );
                        });
                    });
                    ui.with_layout(Layout::right_to_left(Align::Min), |ui| {
                        if term_text_action(ui, s.copy, c.faint, true, c).clicked() {
                            *copy_out = Some(msg.content.clone());
                        }
                    });
                });
            }
            MessageRole::Assistant => {
                let gutter_col = if msg.is_error {
                    c.danger
                } else if is_streaming {
                    c.accent
                } else {
                    c.line
                };

                let start_y = ui.cursor().top();
                let left_x = ui.cursor().left();

                ui.horizontal_top(|ui| {
                    ui.add_space(20.0);
                    ui.vertical(|ui| {
                        ui.set_width(ui.available_width());

                        // Optional collapsible reasoning section
                        if !msg.reasoning.trim().is_empty() {
                            let expanded = self.expanded_reasoning.contains(&msg.id);
                            let label = format!(
                                "{} {}  {}",
                                if expanded { "▾" } else { "▸" },
                                if is_streaming && msg.content.is_empty() {
                                    s.thinking_in_progress
                                } else {
                                    s.thinking_process
                                },
                                s.chars_count(msg.reasoning.chars().count())
                            );
                            if ui
                                .add(
                                    egui::Label::new(
                                        RichText::new(label).font(font_small()).color(c.dim),
                                    )
                                    .sense(Sense::click()),
                                )
                                .on_hover_cursor(CursorIcon::PointingHand)
                                .clicked()
                            {
                                if expanded {
                                    self.expanded_reasoning.remove(&msg.id);
                                } else {
                                    self.expanded_reasoning.insert(msg.id.clone());
                                }
                            }
                            if expanded {
                                Frame::none()
                                    .inner_margin(Margin {
                                        left: 14.0,
                                        right: 0.0,
                                        top: 4.0,
                                        bottom: 8.0,
                                    })
                                    .show(ui, |ui| {
                                        ui.label(
                                            RichText::new(&msg.reasoning)
                                                .font(font_small())
                                                .color(c.dim),
                                        );
                                    });
                            }
                            ui.add_space(6.0);
                        }

                        if msg.is_error {
                            ui.horizontal_wrapped(|ui| {
                                ui.label(RichText::new("✗ ").font(font_body()).color(c.danger));
                                ui.label(
                                    RichText::new(&msg.content)
                                        .font(font_body())
                                        .color(c.danger),
                                );
                            });
                        } else if msg.content.is_empty() && is_streaming {
                            ui.horizontal(|ui| {
                                draw_blinking_cursor(ui, c);
                                ui.add_space(8.0);
                                ui.label(
                                    RichText::new(if msg.reasoning.is_empty() {
                                        s.waiting_response
                                    } else {
                                        s.thinking_in_progress
                                    })
                                    .font(font_small())
                                    .color(c.dim),
                                );
                                if let Some((elapsed, _, _)) = live_snap {
                                    if self.settings.show_metrics && elapsed > 0 {
                                        ui.add_space(8.0);
                                        ui.label(
                                            RichText::new(format_duration(elapsed))
                                                .font(font_tiny())
                                                .color(c.faint),
                                        );
                                    }
                                }
                            });
                        } else {
                            render_markdown(ui, &msg.content, c, s, copy_out);
                            if is_streaming {
                                ui.add_space(6.0);
                                ui.horizontal(|ui| {
                                    draw_blinking_cursor(ui, c);
                                    if let Some((elapsed, spd, est_out)) = live_snap {
                                        if self.settings.show_metrics {
                                            ui.add_space(10.0);
                                            let mut parts = Vec::new();
                                            if let Some(sp) = spd {
                                                parts.push(format_speed(sp, true));
                                            }
                                            if est_out > 0 {
                                                parts.push(format!("~{est_out}t"));
                                            }
                                            parts.push(format_duration(elapsed));
                                            ui.label(
                                                RichText::new(parts.join("  "))
                                                    .font(font_tiny())
                                                    .color(c.dim),
                                            );
                                        }
                                    }
                                });
                            }
                        }

                        // Metrics summary & expandable breakdown
                        if !is_streaming && self.settings.show_metrics && !msg.is_error {
                            if let Some(metrics) = &msg.metrics {
                                ui.add_space(8.0);
                                self.render_message_metrics(ui, &msg.id, metrics, c, s);
                            }
                        }

                        // Footer actions & timestamp
                        if !is_streaming {
                            ui.add_space(4.0);
                            ui.horizontal(|ui| {
                                if !msg.content.trim().is_empty() && !msg.is_error {
                                    if term_text_action(ui, s.copy, c.dim, true, c).clicked() {
                                        *copy_out = Some(msg.content.clone());
                                    }
                                }
                                if can_regenerate {
                                    let lbl = if msg.is_error { s.retry } else { s.regenerate };
                                    let col = if msg.is_error { c.accent } else { c.dim };
                                    if term_text_action(ui, lbl, col, true, c).clicked() {
                                        *regen_out = true;
                                    }
                                }
                                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                    ui.label(
                                        RichText::new(format_hhmm(msg.timestamp_ms))
                                            .font(font_tiny())
                                            .color(c.faint),
                                    );
                                });
                            });
                        }
                    });
                });

                let end_y = ui.cursor().top();
                if end_y > start_y + 6.0 {
                    ui.painter().rect_filled(
                        Rect::from_min_max(
                            Pos2::new(left_x + 4.0, start_y + 3.0),
                            Pos2::new(left_x + 6.0, end_y - 3.0),
                        ),
                        Rounding::ZERO,
                        gutter_col,
                    );
                }
            }
            MessageRole::System => {}
        }
    }

    fn render_message_metrics(
        &mut self,
        ui: &mut Ui,
        msg_id: &str,
        metrics: &MessageMetrics,
        c: TermColors,
        s: &'static Strings,
    ) {
        let expanded = self.expanded_metrics.contains(msg_id);
        let est = if metrics.is_estimated { "~" } else { "" };

        let mut summary = Vec::new();
        if let Some(spd) = metrics.tokens_per_second {
            summary.push(format_speed(spd, metrics.is_estimated));
        }
        let mut tok_pair = Vec::new();
        if let Some(p) = metrics.prompt_tokens {
            tok_pair.push(format!("{est}↑{}", format_compact_count(p)));
        }
        if let Some(o) = metrics.completion_tokens {
            tok_pair.push(format!("{est}↓{}", format_compact_count(o)));
        }
        if !tok_pair.is_empty() {
            summary.push(tok_pair.join(" "));
        }
        if let Some(ttft) = metrics.ttft_ms {
            summary.push(format!("{} {}", s.ttft_label, format_duration(ttft)));
        } else {
            summary.push(format_duration(metrics.duration_ms));
        }
        summary.push(if expanded { "▾" } else { "▸" }.to_string());

        let resp = ui
            .add(
                egui::Label::new(
                    RichText::new(summary.join("  "))
                        .font(font_tiny())
                        .color(c.dim),
                )
                .sense(Sense::click()),
            )
            .on_hover_cursor(CursorIcon::PointingHand);
        if resp.clicked() {
            if expanded {
                self.expanded_metrics.remove(msg_id);
            } else {
                self.expanded_metrics.insert(msg_id.to_string());
            }
        }

        if expanded {
            let start_y = ui.cursor().top() + 3.0;
            let left_x = ui.cursor().left();
            Frame::none()
                .inner_margin(Margin {
                    left: 10.0,
                    right: 0.0,
                    top: 4.0,
                    bottom: 4.0,
                })
                .show(ui, |ui| {
                    let model_label: Vec<&str> = [
                        metrics.provider_name.as_deref(),
                        metrics.model.as_deref(),
                    ]
                    .into_iter()
                    .flatten()
                    .filter(|x| !x.is_empty())
                    .collect();
                    if !model_label.is_empty() {
                        metric_detail_row(ui, "model", &model_label.join(" / "), c);
                    }
                    if let Some(spd) = metrics.tokens_per_second {
                        let note = if metrics.is_estimated {
                            s.estimated_note
                        } else {
                            ""
                        };
                        metric_detail_row(
                            ui,
                            "speed",
                            &format!("{}{note}", format_speed(spd, metrics.is_estimated)),
                            c,
                        );
                    }
                    let mut lat = Vec::new();
                    if let Some(ttft) = metrics.ttft_ms {
                        lat.push(format!("{} {}", s.ttft_label, format_duration(ttft)));
                    }
                    lat.push(format!(
                        "{} {}",
                        s.total_label,
                        format_duration(metrics.duration_ms)
                    ));
                    metric_detail_row(ui, "latency", &lat.join("   "), c);

                    let mut toks = Vec::new();
                    if let Some(p) = metrics.prompt_tokens {
                        toks.push(format!("↑ {est}{p}"));
                    }
                    if let Some(o) = metrics.completion_tokens {
                        toks.push(format!("↓ {est}{o}"));
                    }
                    if let Some(t) = metrics.total_tokens {
                        toks.push(format!("Σ {est}{t}"));
                    }
                    if !toks.is_empty() {
                        metric_detail_row(ui, "tokens", &toks.join("  "), c);
                    }

                    let mut extra = Vec::new();
                    if let Some(eff) = metrics.thinking_effort {
                        extra.push(format!("{} {}", s.thinking_prefix, s.thinking_label(eff)));
                    }
                    if let Some(cache) = metrics.cached_tokens {
                        if cache > 0 {
                            extra.push(format!("cache {cache} hit"));
                        }
                    }
                    if let Some(r) = metrics.reasoning_tokens {
                        if r > 0 {
                            extra.push(format!("think {est}{r} tok"));
                        }
                    }
                    if !extra.is_empty() {
                        metric_detail_row(ui, "details", &extra.join("   "), c);
                    }
                    if let Some(reason) = &metrics.finish_reason {
                        if !reason.is_empty() {
                            metric_detail_row(ui, "finish", &s.finish_reason(Some(reason)), c);
                        }
                    }
                });
            let end_y = ui.cursor().top() - 2.0;
            if end_y > start_y {
                ui.painter().rect_filled(
                    Rect::from_min_max(Pos2::new(left_x, start_y), Pos2::new(left_x + 1.0, end_y)),
                    Rounding::ZERO,
                    c.line,
                );
            }
        }
    }

    fn compute_live_speed(&self, stream: &ActiveStream, messages: &[ChatMessage]) -> Option<f32> {
        let first = stream.first_token_at?;
        let msg = messages.iter().find(|m| m.id == stream.message_id)?;
        let out = estimate_tokens(&msg.content) + estimate_tokens(&msg.reasoning);
        if out == 0 {
            return None;
        }
        let gen_ms = first.elapsed().as_millis().max(150) as f32;
        Some(out as f32 * 1000.0 / gen_ms)
    }

    fn render_settings_pane(&mut self, ctx: &Context, c: TermColors, s: &'static Strings) {
        let mut save_clicked = false;
        let mut test_clicked = false;
        let mut fetch_clicked = false;
        let mut back_clicked = false;

        // Top bar
        TopBottomPanel::top("settings_top")
            .exact_height(46.0)
            .frame(Frame::none().fill(c.bg))
            .show(ctx, |ui| {
                Frame::none()
                    .inner_margin(Margin::symmetric(14.0, 9.0))
                    .show(ui, |ui| {
                        ui.horizontal(|ui| {
                            if term_text_action(ui, s.back_btn, c.dim, true, c).clicked() {
                                back_clicked = true;
                            }
                            ui.add_space(10.0);
                            ui.label(RichText::new("~/").font(font_title()).color(c.faint));
                            ui.label(RichText::new("config").font(font_title()).color(c.text));
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.label(
                                    RichText::new(s.esc_back).font(font_tiny()).color(c.faint),
                                );
                            });
                        });
                    });
                hairline_h(ui, c);
            });

        // Bottom bar
        let editing_idx = self
            .draft_settings
            .providers
            .iter()
            .position(|p| p.id == self.draft_selected_provider_id)
            .unwrap_or(0);
        let can_test = !self.draft_settings.providers[editing_idx]
            .base_url
            .trim()
            .is_empty()
            && !self.is_testing_connection;
        let can_save = !self.draft_settings.providers[editing_idx]
            .base_url
            .trim()
            .is_empty()
            && !self.draft_settings.providers[editing_idx]
                .model
                .trim()
                .is_empty();

        TopBottomPanel::bottom("settings_bottom")
            .frame(Frame::none().fill(c.bar))
            .show(ctx, |ui| {
                hairline_h(ui, c);
                Frame::none()
                    .inner_margin(Margin::symmetric(24.0, 10.0))
                    .show(ui, |ui| {
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if term_button(ui, s.save_and_enable, true, can_save, 156.0, c)
                                .clicked()
                            {
                                save_clicked = true;
                            }
                            ui.add_space(10.0);
                            let test_lbl = if self.is_testing_connection {
                                format!(
                                    "{} {}",
                                    ascii_spinner_char(ui.input(|i| i.time)),
                                    s.testing
                                )
                            } else {
                                s.test_connection.to_string()
                            };
                            if term_button(ui, &test_lbl, false, can_test, 146.0, c).clicked() {
                                test_clicked = true;
                            }
                        });
                    });
            });

        egui::CentralPanel::default()
            .frame(Frame::none().fill(c.bg))
            .show(ctx, |ui| {
                ScrollArea::vertical()
                    .id_salt("settings_scroll")
                    .auto_shrink([false, false])
                    .show(ui, |ui| {
                        let avail = ui.available_width();
                        let col_w = (avail - 48.0).clamp(360.0, 760.0);
                        let pad = ((avail - col_w) * 0.5).max(16.0);

                        Frame::none()
                            .inner_margin(Margin {
                                left: pad,
                                right: pad,
                                top: 20.0,
                                bottom: 24.0,
                            })
                            .show(ui, |ui| {
                                ui.set_width(col_w);

                                // # Providers
                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new(s.section_providers_edit)
                                            .font(font_small())
                                            .color(c.dim),
                                    );
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if term_text_action(ui, s.add_provider, c.accent, true, c)
                                            .clicked()
                                        {
                                            let next_n = self.draft_settings.providers.len() + 1;
                                            let new_p = ProviderConfig {
                                                id: Uuid::new_v4().to_string(),
                                                name: s.custom_provider_indexed(next_n),
                                                protocol: ApiProtocol::OpenAiCompat,
                                                base_url: String::new(),
                                                api_key: String::new(),
                                                model: String::new(),
                                                cached_models: Vec::new(),
                                            };
                                            self.draft_selected_provider_id = new_p.id.clone();
                                            self.draft_settings.providers.push(new_p);
                                            self.connection_status = None;
                                            self.show_api_key = false;
                                        }
                                    });
                                });
                                ui.add_space(10.0);

                                let mut pick_id: Option<String> = None;
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = Vec2::new(8.0, 8.0);
                                    for p in &self.draft_settings.providers {
                                        let lbl = if p.is_ready() {
                                            format!("{} •", p.name)
                                        } else {
                                            p.name.clone()
                                        };
                                        if term_token(
                                            ui,
                                            &lbl,
                                            p.id == self.draft_selected_provider_id,
                                            c,
                                        )
                                        .clicked()
                                        {
                                            pick_id = Some(p.id.clone());
                                        }
                                    }
                                });
                                if let Some(pid) = pick_id {
                                    self.draft_selected_provider_id = pid;
                                    self.connection_status = None;
                                    self.show_api_key = false;
                                }

                                ui.add_space(20.0);
                                let idx = self
                                    .draft_settings
                                    .providers
                                    .iter()
                                    .position(|p| p.id == self.draft_selected_provider_id)
                                    .unwrap_or(0);
                                let provider_count = self.draft_settings.providers.len();
                                let mut delete_current = false;

                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new(s.connection_section(
                                            &self.draft_settings.providers[idx].name,
                                        ))
                                        .font(font_small())
                                        .color(c.dim),
                                    );
                                    if provider_count > 1 {
                                        ui.with_layout(
                                            Layout::right_to_left(Align::Center),
                                            |ui| {
                                                if term_text_action(
                                                    ui, s.delete, c.danger, true, c,
                                                )
                                                .clicked()
                                                {
                                                    delete_current = true;
                                                }
                                            },
                                        );
                                    }
                                });

                                if delete_current && provider_count > 1 {
                                    self.draft_settings.providers.remove(idx);
                                    self.draft_selected_provider_id =
                                        self.draft_settings.providers[0].id.clone();
                                    self.connection_status = None;
                                    return;
                                }

                                ui.add_space(10.0);
                                let editing_id = self.draft_settings.providers[idx].id.clone();
                                let editing_proto = self.draft_settings.providers[idx].protocol;

                                // name
                                term_text_field(
                                    ui,
                                    "name",
                                    &mut self.draft_settings.providers[idx].name,
                                    s.provider_name_placeholder,
                                    false,
                                    c,
                                );
                                ui.add_space(10.0);

                                // protocol
                                ui.label(RichText::new("protocol").font(font_tiny()).color(c.dim));
                                ui.add_space(5.0);
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = Vec2::new(8.0, 8.0);
                                    for proto in ApiProtocol::ALL {
                                        if term_token(
                                            ui,
                                            s.protocol_label(proto),
                                            editing_proto == proto,
                                            c,
                                        )
                                        .clicked()
                                        {
                                            let p = &mut self.draft_settings.providers[idx];
                                            p.protocol = proto;
                                            if p.base_url.trim().is_empty() {
                                                p.base_url = match proto {
                                                    ApiProtocol::OpenAiCompat => {
                                                        "https://api.openai.com/v1"
                                                    }
                                                    ApiProtocol::Anthropic => {
                                                        "https://api.anthropic.com/v1"
                                                    }
                                                    ApiProtocol::Gemini => {
                                                        "https://generativelanguage.googleapis.com/v1beta"
                                                    }
                                                }
                                                .to_string();
                                            }
                                            if p.model.trim().is_empty() {
                                                p.model = match proto {
                                                    ApiProtocol::OpenAiCompat => "gpt-4o-mini",
                                                    ApiProtocol::Anthropic => "claude-sonnet-4-5",
                                                    ApiProtocol::Gemini => "gemini-2.5-flash",
                                                }
                                                .to_string();
                                            }
                                            self.connection_status = None;
                                        }
                                    }
                                });
                                ui.add_space(12.0);

                                // endpoint
                                let url_changed = term_text_field(
                                    ui,
                                    "endpoint",
                                    &mut self.draft_settings.providers[idx].base_url,
                                    "https://api.openai.com/v1",
                                    false,
                                    c,
                                );
                                if url_changed {
                                    self.connection_status = None;
                                }
                                let preview = preview_endpoint(
                                    self.draft_settings.providers[idx].protocol,
                                    &self.draft_settings.providers[idx].base_url,
                                    &self.draft_settings.providers[idx].model,
                                );
                                if !preview.is_empty() {
                                    ui.add_space(3.0);
                                    ui.label(
                                        RichText::new(format!("→ {preview}"))
                                            .font(font_tiny())
                                            .color(c.faint),
                                    );
                                }
                                ui.add_space(12.0);

                                // api key
                                let local = is_local_endpoint(
                                    &self.draft_settings.providers[idx].base_url,
                                );
                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new(if local {
                                            s.api_key_local_label
                                        } else {
                                            "api key"
                                        })
                                        .font(font_tiny())
                                        .color(c.dim),
                                    );
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if term_text_action(
                                            ui,
                                            if self.show_api_key { s.hide } else { s.show },
                                            c.dim,
                                            true,
                                            c,
                                        )
                                        .clicked()
                                        {
                                            self.show_api_key = !self.show_api_key;
                                        }
                                    });
                                });
                                ui.add_space(4.0);
                                let key_changed = term_input_box(
                                    ui,
                                    &mut self.draft_settings.providers[idx].api_key,
                                    "sk-...",
                                    !self.show_api_key,
                                    c,
                                );
                                if key_changed {
                                    self.connection_status = None;
                                }
                                ui.add_space(12.0);

                                // model + [Load models]
                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new("model").font(font_tiny()).color(c.dim),
                                    );
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        let load_lbl = if self.is_fetching_models {
                                            format!(
                                                "{} {}",
                                                ascii_spinner_char(ui.input(|i| i.time)),
                                                s.loading
                                            )
                                        } else {
                                            s.load_models.to_string()
                                        };
                                        let can_load = !self.is_fetching_models
                                            && !self.draft_settings.providers[idx]
                                                .base_url
                                                .trim()
                                                .is_empty();
                                        if term_text_action(
                                            ui,
                                            &load_lbl,
                                            c.accent,
                                            can_load,
                                            c,
                                        )
                                        .clicked()
                                        {
                                            fetch_clicked = true;
                                        }
                                    });
                                });
                                ui.add_space(4.0);
                                term_input_box(
                                    ui,
                                    &mut self.draft_settings.providers[idx].model,
                                    "gpt-4o-mini",
                                    false,
                                    c,
                                );

                                // Discovered models
                                let discovered = self
                                    .models_by_provider
                                    .get(&editing_id)
                                    .filter(|v| !v.is_empty())
                                    .cloned()
                                    .unwrap_or_else(|| {
                                        self.draft_settings.providers[idx].cached_models.clone()
                                    });
                                if !discovered.is_empty() {
                                    ui.add_space(10.0);
                                    ui.label(
                                        RichText::new(s.available_models_count(discovered.len()))
                                            .font(font_tiny())
                                            .color(c.dim),
                                    );
                                    ui.add_space(6.0);
                                    ui.horizontal_wrapped(|ui| {
                                        ui.spacing_mut().item_spacing = Vec2::new(6.0, 6.0);
                                        for m in discovered.iter().take(24) {
                                            let sel = self.draft_settings.providers[idx].model == *m;
                                            if term_token(ui, m, sel, c).clicked() {
                                                self.draft_settings.providers[idx].model =
                                                    m.clone();
                                            }
                                        }
                                    });
                                }

                                // Connection test banner
                                if let Some(status) = &self.connection_status {
                                    ui.add_space(12.0);
                                    let (ok, msg) = match status {
                                        ConnectionStatus::Success(m) => (true, m.as_str()),
                                        ConnectionStatus::Error(m) => (false, m.as_str()),
                                    };
                                    let col = if ok { c.ok } else { c.danger };
                                    let prefix = if ok { "✓ " } else { "✗ " };
                                    Frame::none()
                                        .fill(c.bar)
                                        .stroke(Stroke::new(1.0_f32, col))
                                        .rounding(Rounding::same(3.0))
                                        .inner_margin(Margin::symmetric(12.0, 9.0))
                                        .show(ui, |ui| {
                                            ui.label(
                                                RichText::new(format!("{prefix}{msg}"))
                                                    .font(font_small())
                                                    .color(col),
                                            );
                                        });
                                }

                                ui.add_space(22.0);
                                hairline_h(ui, c);
                                ui.add_space(18.0);

                                // # Generation
                                ui.label(
                                    RichText::new(s.section_generation)
                                        .font(font_small())
                                        .color(c.dim),
                                );
                                ui.add_space(10.0);

                                ui.label(
                                    RichText::new(s.system_prompt_label)
                                        .font(font_tiny())
                                        .color(c.dim),
                                );
                                ui.add_space(4.0);
                                Frame::none()
                                    .fill(c.code_bg)
                                    .stroke(Stroke::new(1.0_f32, c.line))
                                    .rounding(Rounding::same(3.0))
                                    .inner_margin(Margin::symmetric(10.0, 8.0))
                                    .show(ui, |ui| {
                                        ui.add_sized(
                                            Vec2::new(ui.available_width(), 58.0),
                                            TextEdit::multiline(
                                                &mut self.draft_settings.system_prompt,
                                            )
                                            .font(font_body())
                                            .text_color(c.text)
                                            .hint_text(
                                                RichText::new(s.system_prompt_placeholder)
                                                    .color(c.faint),
                                            )
                                            .frame(false)
                                            .desired_rows(3),
                                        );
                                    });

                                ui.add_space(14.0);
                                let t_val = self.draft_settings.temperature;
                                let hint = if t_val <= 0.3 {
                                    s.temp_precise
                                } else if t_val <= 0.9 {
                                    s.temp_balanced
                                } else {
                                    s.temp_creative
                                };
                                ui.horizontal(|ui| {
                                    ui.label(RichText::new("temp").font(font_tiny()).color(c.dim));
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if term_text_action(ui, "+", c.dim, t_val < 2.0, c)
                                            .clicked()
                                        {
                                            self.draft_settings.temperature =
                                                ((t_val + 0.1).min(2.0) * 10.0).round() / 10.0;
                                        }
                                        ui.label(
                                            RichText::new(format!("{t_val:.1} {hint}"))
                                                .font(font_small())
                                                .color(c.accent),
                                        );
                                        if term_text_action(ui, "-", c.dim, t_val > 0.0, c)
                                            .clicked()
                                        {
                                            self.draft_settings.temperature =
                                                ((t_val - 0.1).max(0.0) * 10.0).round() / 10.0;
                                        }
                                    });
                                });
                                term_range_bar(ui, &mut self.draft_settings.temperature, c);
                                ui.horizontal(|ui| {
                                    let marks = ["0.0", "0.5", "1.0", "1.5", "2.0"];
                                    let step = ui.available_width() / 4.0;
                                    for (i, mark) in marks.iter().enumerate() {
                                        if i > 0 {
                                            ui.add_space((step - 28.0).max(0.0));
                                        }
                                        ui.label(
                                            RichText::new(*mark).font(font_tiny()).color(c.faint),
                                        );
                                    }
                                });

                                ui.add_space(14.0);
                                ui.label(
                                    RichText::new(s.thinking_depth_label)
                                        .font(font_tiny())
                                        .color(c.dim),
                                );
                                ui.add_space(6.0);
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = Vec2::new(8.0, 8.0);
                                    for effort in ThinkingEffort::ALL {
                                        if term_token(
                                            ui,
                                            s.thinking_label(effort),
                                            self.draft_settings.thinking_effort == effort,
                                            c,
                                        )
                                        .clicked()
                                        {
                                            self.draft_settings.thinking_effort = effort;
                                        }
                                    }
                                });
                                ui.add_space(4.0);
                                ui.label(
                                    RichText::new(format!(
                                        "→ {}",
                                        s.protocol_hint(
                                            self.draft_settings.thinking_effort,
                                            editing_proto
                                        )
                                    ))
                                    .font(font_tiny())
                                    .color(c.faint),
                                );

                                ui.add_space(14.0);
                                toggle_row(
                                    ui,
                                    "stream",
                                    s.stream_desc,
                                    &mut self.draft_settings.stream_responses,
                                    c,
                                    s,
                                );
                                ui.add_space(10.0);
                                toggle_row(
                                    ui,
                                    "metrics",
                                    s.metrics_desc,
                                    &mut self.draft_settings.show_metrics,
                                    c,
                                    s,
                                );

                                ui.add_space(20.0);
                                hairline_h(ui, c);
                                ui.add_space(16.0);

                                // # Appearance
                                ui.label(
                                    RichText::new(s.section_appearance)
                                        .font(font_small())
                                        .color(c.dim),
                                );
                                ui.add_space(8.0);
                                ui.horizontal(|ui| {
                                    ui.spacing_mut().item_spacing = Vec2::new(8.0, 8.0);
                                    for mode in ThemeMode::ALL {
                                        if term_token(
                                            ui,
                                            s.theme_label(mode),
                                            self.draft_settings.theme_mode == mode,
                                            c,
                                        )
                                        .clicked()
                                        {
                                            self.draft_settings.theme_mode = mode;
                                        }
                                    }
                                });

                                ui.add_space(18.0);

                                // # Language
                                ui.label(
                                    RichText::new(s.section_language)
                                        .font(font_small())
                                        .color(c.dim),
                                );
                                ui.add_space(8.0);
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = Vec2::new(8.0, 8.0);
                                    for lang in AppLanguage::ALL {
                                        if term_token(
                                            ui,
                                            s.language_label(lang),
                                            self.draft_settings.language == lang,
                                            c,
                                        )
                                        .clicked()
                                        {
                                            self.draft_settings.language = lang;
                                        }
                                    }
                                });
                            });
                    });
            });

        if back_clicked {
            self.show_settings = false;
        }
        if test_clicked {
            let mut draft = self.draft_settings.clone();
            draft.active_provider_id = self.draft_selected_provider_id.clone();
            self.start_test_connection(ctx, draft);
        }
        if fetch_clicked {
            let mut draft = self.draft_settings.clone();
            draft.active_provider_id = self.draft_selected_provider_id.clone();
            self.start_fetch_models(ctx, draft);
        }
        if save_clicked {
            let mut cleaned = self.draft_settings.clone();
            cleaned.active_provider_id = self.draft_selected_provider_id.clone();
            let saved_strings = strings_for(cleaned.language);
            for p in &mut cleaned.providers {
                p.name = p.name.trim().to_string();
                if p.name.is_empty() {
                    p.name = saved_strings.custom_provider_default.to_string();
                }
                p.base_url = p.base_url.trim().to_string();
                p.api_key = p.api_key.trim().to_string();
                p.model = p.model.trim().to_string();
                if let Some(m) = self.models_by_provider.get(&p.id) {
                    if !m.is_empty() {
                        p.cached_models = m.clone();
                    }
                }
            }
            cleaned.system_prompt = cleaned.system_prompt.trim().to_string();
            cleaned = cleaned.normalized();
            let active_name = cleaned.active_provider().name.clone();
            self.settings = cleaned;
            self.store.save_settings(&self.settings);
            self.show_settings = false;
            self.set_notice(saved_strings.saved_settings_notice(&active_name));
        }
    }

    fn render_modals(&mut self, ctx: &Context, c: TermColors, s: &'static Strings) {
        if let Some(del_id) = self.pending_delete_id.clone() {
            let (raw_title, is_empty) = self
                .conversations
                .iter()
                .find(|x| x.id == del_id)
                .map(|x| (x.title.clone(), x.messages.is_empty()))
                .unwrap_or_else(|| (String::new(), true));
            let title = s.display_title(&raw_title, is_empty).to_string();
            egui::Window::new("delete_conversation_modal")
                .title_bar(false)
                .collapsible(false)
                .resizable(false)
                .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
                .fixed_size(Vec2::new(380.0, 0.0))
                .frame(
                    Frame::none()
                        .fill(c.bar)
                        .stroke(Stroke::new(1.0_f32, c.line))
                        .rounding(Rounding::same(4.0))
                        .inner_margin(Margin::same(18.0)),
                )
                .show(ctx, |ui| {
                    ui.label(
                        RichText::new(s.delete_dialog_title)
                            .font(font_title())
                            .color(c.text),
                    );
                    ui.add_space(8.0);
                    ui.label(
                        RichText::new(s.delete_dialog_body(&title))
                            .font(font_small())
                            .color(c.dim),
                    );
                    ui.add_space(16.0);
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if term_text_action(ui, s.delete, c.danger, true, c).clicked() {
                            self.pending_delete_id = None;
                            self.delete_conversation(&del_id);
                        }
                        if term_text_action(ui, s.cancel, c.dim, true, c).clicked() {
                            self.pending_delete_id = None;
                        }
                    });
                });
            return;
        }

        match self.modal {
            ModalState::None => {}
            ModalState::ConfirmClear => {
                egui::Window::new("confirm_clear_modal")
                    .title_bar(false)
                    .collapsible(false)
                    .resizable(false)
                    .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
                    .fixed_size(Vec2::new(380.0, 0.0))
                    .frame(
                        Frame::none()
                            .fill(c.bar)
                            .stroke(Stroke::new(1.0_f32, c.line))
                            .rounding(Rounding::same(4.0))
                            .inner_margin(Margin::same(18.0)),
                    )
                    .show(ctx, |ui| {
                        ui.label(
                            RichText::new(s.clear_dialog_title)
                                .font(font_title())
                                .color(c.text),
                        );
                        ui.add_space(8.0);
                        ui.label(
                            RichText::new(s.clear_dialog_body)
                                .font(font_small())
                                .color(c.dim),
                        );
                        ui.add_space(16.0);
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if term_text_action(ui, s.clear, c.danger, true, c).clicked() {
                                self.modal = ModalState::None;
                                self.clear_active_conversation();
                            }
                            if term_text_action(ui, s.cancel, c.dim, true, c).clicked() {
                                self.modal = ModalState::None;
                            }
                        });
                    });
            }

            ModalState::ThinkingPicker => {
                let provider = self.settings.active_provider().clone();
                let current = self.settings.thinking_effort;
                egui::Window::new("thinking_picker")
                    .title_bar(false)
                    .collapsible(false)
                    .resizable(false)
                    .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
                    .fixed_size(Vec2::new(460.0, 0.0))
                    .frame(
                        Frame::none()
                            .fill(c.bar)
                            .stroke(Stroke::new(1.0_f32, c.line))
                            .rounding(Rounding::same(4.0))
                            .inner_margin(Margin::same(0.0)),
                    )
                    .show(ctx, |ui| {
                        Frame::none()
                            .inner_margin(Margin::symmetric(16.0, 12.0))
                            .show(ui, |ui| {
                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new("~/").font(font_title()).color(c.faint),
                                    );
                                    ui.label(
                                        RichText::new("thinking").font(font_title()).color(c.text),
                                    );
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if term_text_action(ui, "Esc", c.dim, true, c).clicked() {
                                            self.modal = ModalState::None;
                                        }
                                    });
                                });
                                ui.label(
                                    RichText::new(format!(
                                        "{} ({})",
                                        provider.name,
                                        s.protocol_label(provider.protocol)
                                    ))
                                    .font(font_tiny())
                                    .color(c.dim),
                                );
                            });
                        hairline_h(ui, c);

                        for effort in ThinkingEffort::ALL {
                            let sel = effort == current;
                            let (rect, resp) = ui.allocate_exact_size(
                                Vec2::new(ui.available_width(), 48.0),
                                Sense::click(),
                            );
                            if sel || resp.hovered() {
                                ui.painter().rect_filled(rect, Rounding::ZERO, c.raised);
                            }
                            if sel {
                                ui.painter().text(
                                    Pos2::new(rect.left() + 14.0, rect.center().y),
                                    egui::Align2::LEFT_CENTER,
                                    "▌",
                                    font_body(),
                                    c.accent,
                                );
                            }
                            ui.painter().text(
                                Pos2::new(rect.left() + 34.0, rect.top() + 16.0),
                                egui::Align2::LEFT_CENTER,
                                s.thinking_label(effort),
                                font_body(),
                                if sel { c.accent } else { c.text },
                            );
                            ui.painter().text(
                                Pos2::new(rect.left() + 34.0, rect.top() + 34.0),
                                egui::Align2::LEFT_CENTER,
                                s.protocol_hint(effort, provider.protocol),
                                font_tiny(),
                                c.dim,
                            );
                            if resp.on_hover_cursor(CursorIcon::PointingHand).clicked() {
                                self.settings.thinking_effort = effort;
                                self.store.save_settings(&self.settings);
                                self.modal = ModalState::None;
                                self.set_notice(s.thinking_notice(effort));
                            }
                        }

                        Frame::none()
                            .inner_margin(Margin::symmetric(16.0, 10.0))
                            .show(ui, |ui| {
                                ui.label(
                                    RichText::new(s.thinking_fallback_note)
                                        .font(font_tiny())
                                        .color(c.faint),
                                );
                            });
                    });
            }

            ModalState::SessionStats => {
                let conv = self.active_conversation().cloned();
                let Some(stats) = conv.as_ref().and_then(summarize_conversation) else {
                    self.modal = ModalState::None;
                    return;
                };
                let title = conv
                    .map(|x| s.display_title(&x.title, x.messages.is_empty()).to_string())
                    .unwrap_or_else(|| s.new_chat.to_string());
                render_stats_modal(ctx, &title, &stats, c, s, &mut self.modal);
            }

            ModalState::ModelPicker => {
                let providers = self.settings.providers.clone();
                let active_pid = self.settings.active_provider().id.clone();
                let browsing = providers
                    .iter()
                    .find(|p| p.id == self.picker_provider_id)
                    .unwrap_or(&providers[0])
                    .clone();
                let models = self.models_for_provider(&browsing.id);
                let query = self.picker_query.trim().to_string();
                let filtered: Vec<String> = if query.is_empty() {
                    models.clone()
                } else {
                    let ql = query.to_lowercase();
                    models
                        .iter()
                        .filter(|m| m.to_lowercase().contains(&ql))
                        .cloned()
                        .collect()
                };
                let show_custom = !query.is_empty()
                    && !models.iter().any(|m| m.eq_ignore_ascii_case(&query));

                let mut picked: Option<(String, String)> = None;
                let mut fetch_req = false;
                let mut go_settings = false;

                egui::Window::new("model_picker")
                    .title_bar(false)
                    .collapsible(false)
                    .resizable(false)
                    .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
                    .fixed_size(Vec2::new(560.0, 0.0))
                    .frame(
                        Frame::none()
                            .fill(c.bar)
                            .stroke(Stroke::new(1.0_f32, c.line))
                            .rounding(Rounding::same(4.0))
                            .inner_margin(Margin::same(0.0)),
                    )
                    .show(ctx, |ui| {
                        Frame::none()
                            .inner_margin(Margin::symmetric(16.0, 12.0))
                            .show(ui, |ui| {
                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new(s.switch_provider_and_model)
                                            .font(font_title())
                                            .color(c.text),
                                    );
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if term_text_action(ui, "Esc", c.dim, true, c).clicked() {
                                            self.modal = ModalState::None;
                                        }
                                        let lbl = if self.is_fetching_models {
                                            format!(
                                                "{} {}",
                                                ascii_spinner_char(ui.input(|i| i.time)),
                                                s.loading
                                            )
                                        } else {
                                            s.load_models.to_string()
                                        };
                                        if term_text_action(
                                            ui,
                                            &lbl,
                                            c.accent,
                                            !self.is_fetching_models,
                                            c,
                                        )
                                        .clicked()
                                        {
                                            fetch_req = true;
                                        }
                                    });
                                });

                                ui.add_space(8.0);
                                ui.horizontal_wrapped(|ui| {
                                    ui.spacing_mut().item_spacing = Vec2::new(6.0, 6.0);
                                    for p in &providers {
                                        let lbl = if p.is_ready() {
                                            format!("{} •", p.name)
                                        } else {
                                            p.name.clone()
                                        };
                                        if term_token(ui, &lbl, p.id == browsing.id, c).clicked() {
                                            self.picker_provider_id = p.id.clone();
                                            self.picker_query.clear();
                                        }
                                    }
                                });

                                if !browsing.is_ready() {
                                    ui.add_space(6.0);
                                    ui.horizontal(|ui| {
                                        ui.label(
                                            RichText::new(s.picker_missing_config(&browsing.name))
                                                .font(font_tiny())
                                                .color(c.danger),
                                        );
                                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                            if term_text_action(
                                                ui,
                                                s.open_settings,
                                                c.accent,
                                                true,
                                                c,
                                            )
                                            .clicked()
                                            {
                                                go_settings = true;
                                            }
                                        });
                                    });
                                }

                                ui.add_space(8.0);
                                Frame::none()
                                    .fill(c.bg)
                                    .stroke(Stroke::new(1.0_f32, c.line))
                                    .rounding(Rounding::same(3.0))
                                    .inner_margin(Margin::symmetric(10.0, 7.0))
                                    .show(ui, |ui| {
                                        ui.horizontal(|ui| {
                                            ui.label(
                                                RichText::new(">").font(font_body()).color(c.accent),
                                            );
                                            let resp = ui.add_sized(
                                                Vec2::new(ui.available_width() - 56.0, 22.0),
                                                TextEdit::singleline(&mut self.picker_query)
                                                    .font(font_body())
                                                    .text_color(c.text)
                                                    .hint_text(
                                                        RichText::new(s.picker_search_hint)
                                                            .color(c.dim),
                                                    )
                                                    .frame(false),
                                            );
                                            if self.picker_needs_focus {
                                                resp.request_focus();
                                                self.picker_needs_focus = false;
                                            }
                                            if resp.lost_focus()
                                                && ui.input(|i| i.key_pressed(Key::Enter))
                                            {
                                                if filtered.len() == 1 {
                                                    picked = Some((
                                                        browsing.id.clone(),
                                                        filtered[0].clone(),
                                                    ));
                                                } else if !query.is_empty() {
                                                    picked =
                                                        Some((browsing.id.clone(), query.clone()));
                                                } else if !browsing.model.trim().is_empty() {
                                                    picked = Some((
                                                        browsing.id.clone(),
                                                        browsing.model.clone(),
                                                    ));
                                                }
                                            }
                                            if !models.is_empty() {
                                                ui.with_layout(
                                                    Layout::right_to_left(Align::Center),
                                                    |ui| {
                                                        ui.label(
                                                            RichText::new(format!(
                                                                "{}/{}",
                                                                filtered.len(),
                                                                models.len()
                                                            ))
                                                            .font(font_tiny())
                                                            .color(c.dim),
                                                        );
                                                    },
                                                );
                                            }
                                        });
                                    });
                            });

                        hairline_h(ui, c);

                        ScrollArea::vertical()
                            .id_salt("picker_list")
                            .max_height(300.0)
                            .auto_shrink([false, true])
                            .show(ui, |ui| {
                                ui.spacing_mut().item_spacing = Vec2::ZERO;
                                if show_custom {
                                    if picker_row(
                                        ui,
                                        &s.use_custom_model(&browsing.name, &query),
                                        false,
                                        true,
                                        c,
                                    )
                                    .clicked()
                                    {
                                        picked = Some((browsing.id.clone(), query.clone()));
                                    }
                                }
                                if !browsing.model.trim().is_empty()
                                    && !models.iter().any(|m| m == &browsing.model)
                                    && (query.is_empty()
                                        || browsing
                                            .model
                                            .to_lowercase()
                                            .contains(&query.to_lowercase()))
                                {
                                    if picker_row(
                                        ui,
                                        &browsing.model,
                                        browsing.id == active_pid,
                                        false,
                                        c,
                                    )
                                    .clicked()
                                    {
                                        picked =
                                            Some((browsing.id.clone(), browsing.model.clone()));
                                    }
                                }
                                for m in &filtered {
                                    let sel = browsing.id == active_pid && *m == browsing.model;
                                    if picker_row(ui, m, sel, false, c).clicked() {
                                        picked = Some((browsing.id.clone(), m.clone()));
                                    }
                                }
                                if models.is_empty() && query.is_empty() {
                                    Frame::none()
                                        .inner_margin(Margin::symmetric(16.0, 12.0))
                                        .show(ui, |ui| {
                                            ui.label(
                                                RichText::new(s.picker_empty_hint(
                                                    &browsing.name,
                                                    browsing.protocol,
                                                    &browsing.model,
                                                ))
                                                .font(font_small())
                                                .color(c.dim),
                                            );
                                        });
                                }
                            });
                    });

                if fetch_req {
                    let mut req_settings = self.settings.clone();
                    req_settings.active_provider_id = browsing.id.clone();
                    self.start_fetch_models(ctx, req_settings);
                }
                if go_settings {
                    self.open_settings();
                    self.draft_selected_provider_id = browsing.id;
                }
                if let Some((pid, model)) = picked {
                    if let Some(p) = self.settings.providers.iter_mut().find(|p| p.id == pid) {
                        if !model.trim().is_empty() {
                            p.model = model.trim().to_string();
                        }
                    }
                    self.settings.active_provider_id = pid;
                    self.store.save_settings(&self.settings);
                    let p = self.settings.active_provider();
                    self.set_notice(s.switched_notice(&p.name, &p.model));
                    self.modal = ModalState::None;
                }
            }
        }
    }
}

impl eframe::App for PocketLlmApp {
    fn update(&mut self, ctx: &Context, _frame: &mut eframe::Frame) {
        self.poll_async(ctx);
        self.handle_shortcuts(ctx);

        let effective_theme = if self.show_settings {
            self.draft_settings.theme_mode
        } else {
            self.settings.theme_mode
        };
        if effective_theme != self.last_theme {
            apply_theme(ctx, effective_theme);
            self.last_theme = effective_theme;
        }
        let c = colors_for(effective_theme);

        let effective_lang = if self.show_settings {
            self.draft_settings.language
        } else {
            self.settings.language
        };
        let s = strings_for(effective_lang);

        if self.show_sidebar {
            self.render_sidebar(ctx, c, s);
        }

        if self.show_settings {
            self.render_settings_pane(ctx, c, s);
        } else {
            self.render_chat_main(ctx, c, s);
        }

        self.render_modals(ctx, c, s);
    }
}

fn build_metrics(
    stream: &ActiveStream,
    msg: &ChatMessage,
    duration_ms: u64,
    ttft_ms: Option<u64>,
    override_finish: Option<String>,
) -> MessageMetrics {
    let provider = stream.settings_snapshot.active_provider();
    let (is_estimated, prompt_tokens, completion_tokens, total_tokens, reasoning_tokens, cached_tokens) =
        if let Some(u) = &stream.api_usage {
            let comp = u.completion_tokens.or_else(|| {
                let est = estimate_tokens(&msg.content) + estimate_tokens(&msg.reasoning);
                (est > 0).then_some(est)
            });
            let tot = u.total_tokens.or_else(|| {
                let sum = u.prompt_tokens.unwrap_or(0) + comp.unwrap_or(0);
                (sum > 0).then_some(sum)
            });
            (
                false,
                u.prompt_tokens,
                comp,
                tot,
                u.reasoning_tokens,
                u.cached_tokens,
            )
        } else {
            let p = estimate_messages_tokens(
                &stream.settings_snapshot.system_prompt,
                &stream.history_for_api,
            );
            let out_est = estimate_tokens(&msg.content);
            let r_est = estimate_tokens(&msg.reasoning);
            let c_tot = out_est + r_est;
            (
                true,
                Some(p),
                (c_tot > 0).then_some(c_tot),
                (p + c_tot > 0).then_some(p + c_tot),
                (r_est > 0).then_some(r_est),
                None,
            )
        };

    let gen_ms = match ttft_ms {
        Some(t) if duration_ms > t + 50 => duration_ms - t,
        _ => duration_ms,
    };
    let tokens_per_second = completion_tokens.and_then(|o| {
        if o > 0 && gen_ms > 0 {
            Some(o as f32 * 1000.0 / gen_ms as f32)
        } else {
            None
        }
    });

    MessageMetrics {
        ttft_ms,
        duration_ms,
        prompt_tokens,
        completion_tokens,
        reasoning_tokens,
        total_tokens,
        cached_tokens,
        tokens_per_second,
        is_estimated,
        provider_name: (!provider.name.is_empty()).then(|| provider.name.clone()),
        model: stream
            .reported_model
            .clone()
            .filter(|s| !s.trim().is_empty())
            .or_else(|| (!provider.model.trim().is_empty()).then(|| provider.model.trim().to_string())),
        finish_reason: override_finish.or_else(|| stream.finish_reason.clone()),
        thinking_effort: (stream.settings_snapshot.thinking_effort != ThinkingEffort::Auto)
            .then_some(stream.settings_snapshot.thinking_effort),
    }
}

fn find_message_mut<'a>(
    convs: &'a mut [Conversation],
    conv_id: &str,
    msg_id: &str,
) -> Option<&'a mut ChatMessage> {
    convs
        .iter_mut()
        .find(|c| c.id == conv_id)?
        .messages
        .iter_mut()
        .find(|m| m.id == msg_id)
}

fn render_markdown(
    ui: &mut Ui,
    content: &str,
    c: TermColors,
    s: &'static Strings,
    copy_out: &mut Option<String>,
) {
    let blocks = parse_markdown(content);
    for (idx, block) in blocks.iter().enumerate() {
        if idx > 0 {
            ui.add_space(8.0);
        }
        match block {
            MarkdownBlock::Heading { level, text } => {
                let mut job = egui::text::LayoutJob::default();
                let size = match level {
                    1 => 16.0,
                    2 => 15.0,
                    _ => 14.0,
                };
                job.append(
                    &format!("{} ", "#".repeat(*level)),
                    0.0,
                    egui::TextFormat::simple(
                        egui::FontId::new(size, egui::FontFamily::Monospace),
                        Color32::from_rgba_unmultiplied(c.accent.r(), c.accent.g(), c.accent.b(), 170),
                    ),
                );
                append_inline_job(&mut job, text, size, c.text, c);
                ui.label(job);
            }
            MarkdownBlock::Paragraph(text) => {
                render_inline_paragraph(ui, text, c.text, c);
            }
            MarkdownBlock::BulletItem { marker, text } => {
                ui.horizontal_top(|ui| {
                    ui.label(RichText::new(marker).font(font_body()).color(c.accent));
                    ui.add_space(6.0);
                    render_inline_paragraph(ui, text, c.text, c);
                });
            }
            MarkdownBlock::Quote(text) => {
                let top = ui.cursor().top();
                let left = ui.cursor().left();
                Frame::none()
                    .inner_margin(Margin {
                        left: 14.0,
                        right: 0.0,
                        top: 2.0,
                        bottom: 2.0,
                    })
                    .show(ui, |ui| {
                        render_inline_paragraph(ui, text, c.dim, c);
                    });
                let bot = ui.cursor().top();
                ui.painter().rect_filled(
                    Rect::from_min_max(Pos2::new(left, top), Pos2::new(left + 2.0, bot)),
                    Rounding::ZERO,
                    c.line,
                );
            }
            MarkdownBlock::CodeBlock {
                language,
                code,
                is_closed,
            } => {
                Frame::none()
                    .fill(c.code_bg)
                    .stroke(Stroke::new(1.0_f32, c.line))
                    .rounding(Rounding::same(3.0))
                    .show(ui, |ui| {
                        Frame::none()
                            .inner_margin(Margin::symmetric(10.0, 4.0))
                            .show(ui, |ui| {
                                ui.horizontal(|ui| {
                                    ui.label(
                                        RichText::new(if language.is_empty() {
                                            "text"
                                        } else {
                                            language
                                        })
                                        .font(font_tiny())
                                        .color(c.dim),
                                    );
                                    if !is_closed {
                                        ui.add_space(6.0);
                                        draw_blinking_cursor(ui, c);
                                    }
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if term_text_action(ui, s.copy, c.dim, true, c).clicked() {
                                            *copy_out = Some(code.clone());
                                        }
                                    });
                                });
                            });
                        hairline_h(ui, c);
                        ScrollArea::horizontal()
                            .id_salt(("code_block", idx, code.len()))
                            .auto_shrink([false, true])
                            .show(ui, |ui| {
                                Frame::none()
                                    .inner_margin(Margin::symmetric(12.0, 10.0))
                                    .show(ui, |ui| {
                                        ui.add(
                                            egui::Label::new(
                                                RichText::new(code)
                                                    .font(font_small())
                                                    .color(c.text),
                                            )
                                            .extend(),
                                        );
                                    });
                            });
                    });
            }
            MarkdownBlock::HorizontalRule => {
                let (rect, _) =
                    ui.allocate_exact_size(Vec2::new(ui.available_width(), 8.0), Sense::hover());
                let y = rect.center().y;
                let mut x = rect.left();
                while x < rect.right() {
                    let next = (x + 4.0).min(rect.right());
                    ui.painter()
                        .line_segment([Pos2::new(x, y), Pos2::new(next, y)], Stroke::new(1.0_f32, c.line));
                    x += 8.0;
                }
            }
        }
    }
}

fn render_inline_paragraph(ui: &mut Ui, text: &str, base_color: Color32, c: TermColors) {
    let spans = parse_inline(text);
    let has_link = spans.iter().any(|s| matches!(s, InlineSpan::Link { .. }));
    if !has_link {
        let mut job = egui::text::LayoutJob::default();
        append_inline_job(&mut job, text, 14.0, base_color, c);
        ui.label(job);
    } else {
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = Vec2::ZERO;
            for span in spans {
                match span {
                    InlineSpan::Plain(s) => {
                        ui.label(RichText::new(s).font(font_body()).color(base_color));
                    }
                    InlineSpan::Bold(s) => {
                        ui.label(RichText::new(s).font(font_body()).strong().color(base_color));
                    }
                    InlineSpan::Italic(s) => {
                        ui.label(RichText::new(s).font(font_body()).italics().color(base_color));
                    }
                    InlineSpan::Strike(s) => {
                        ui.label(
                            RichText::new(s)
                                .font(font_body())
                                .strikethrough()
                                .color(base_color),
                        );
                    }
                    InlineSpan::Code(s) => {
                        ui.label(
                            RichText::new(s)
                                .font(font_body())
                                .background_color(c.raised)
                                .color(base_color),
                        );
                    }
                    InlineSpan::Link { label, url } => {
                        ui.hyperlink_to(
                            RichText::new(label).font(font_body()).color(c.accent).underline(),
                            url,
                        );
                    }
                }
            }
        });
    }
}

fn append_inline_job(
    job: &mut egui::text::LayoutJob,
    text: &str,
    size: f32,
    base_color: Color32,
    c: TermColors,
) {
    let font = egui::FontId::new(size, egui::FontFamily::Monospace);
    for span in parse_inline(text) {
        match span {
            InlineSpan::Plain(s) => {
                job.append(&s, 0.0, egui::TextFormat::simple(font.clone(), base_color));
            }
            InlineSpan::Bold(s) => {
                let mut fmt = egui::TextFormat::simple(font.clone(), base_color);
                fmt.color = if c.is_dark {
                    Color32::from_rgb(0xEC, 0xF2, 0xFA)
                } else {
                    Color32::from_rgb(0x0A, 0x15, 0x29)
                };
                job.append(&s, 0.0, fmt);
            }
            InlineSpan::Italic(s) => {
                let mut fmt = egui::TextFormat::simple(font.clone(), base_color);
                fmt.italics = true;
                job.append(&s, 0.0, fmt);
            }
            InlineSpan::Strike(s) => {
                let mut fmt = egui::TextFormat::simple(font.clone(), base_color);
                fmt.strikethrough = Stroke::new(1.0_f32, base_color);
                job.append(&s, 0.0, fmt);
            }
            InlineSpan::Code(s) => {
                let mut fmt = egui::TextFormat::simple(font.clone(), base_color);
                fmt.background = c.raised;
                job.append(&s, 0.0, fmt);
            }
            InlineSpan::Link { label, .. } => {
                let mut fmt = egui::TextFormat::simple(font.clone(), c.accent);
                fmt.underline = Stroke::new(1.0_f32, c.accent);
                job.append(&label, 0.0, fmt);
            }
        }
    }
}

fn render_stats_modal(
    ctx: &Context,
    title: &str,
    stats: &ConversationStats,
    c: TermColors,
    s: &'static Strings,
    modal: &mut ModalState,
) {
    let est = if stats.has_estimated { "~" } else { "" };
    egui::Window::new("session_stats")
        .title_bar(false)
        .collapsible(false)
        .resizable(false)
        .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
        .fixed_size(Vec2::new(450.0, 0.0))
        .frame(
            Frame::none()
                .fill(c.bar)
                .stroke(Stroke::new(1.0_f32, c.line))
                .rounding(Rounding::same(4.0))
                .inner_margin(Margin::same(0.0)),
        )
        .show(ctx, |ui| {
            Frame::none()
                .inner_margin(Margin::symmetric(16.0, 12.0))
                .show(ui, |ui| {
                    ui.horizontal(|ui| {
                        ui.label(RichText::new("~/stats  ").font(font_title()).color(c.faint));
                        ui.label(
                            RichText::new(truncate_chars(title, 22))
                                .font(font_title())
                                .color(c.text),
                        );
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if term_text_action(ui, "Esc", c.dim, true, c).clicked() {
                                *modal = ModalState::None;
                            }
                        });
                    });
                });
            hairline_h(ui, c);
            Frame::none()
                .inner_margin(Margin::symmetric(16.0, 12.0))
                .show(ui, |ui| {
                    config_kv_line(ui, "turns", &s.turns_count(stats.response_count), false, c);
                    config_kv_line(ui, "prompt", &format!("{est}{} tok", stats.total_prompt_tokens), false, c);
                    config_kv_line(ui, "output", &format!("{est}{} tok", stats.total_completion_tokens), false, c);
                    config_kv_line(ui, "total", &format!("{est}{} tok", stats.total_tokens), false, c);
                    if stats.total_cached_tokens > 0 {
                        config_kv_line(ui, "cache", &format!("{} hit", stats.total_cached_tokens), false, c);
                    }
                    if stats.total_reasoning_tokens > 0 {
                        config_kv_line(ui, "think", &format!("{est}{} tok", stats.total_reasoning_tokens), false, c);
                    }
                    if let Some(avg) = stats.average_tok_per_sec {
                        config_kv_line(ui, "avg speed", &format_speed(avg, stats.has_estimated), false, c);
                    }
                    if let Some(ttft) = stats.average_ttft_ms {
                        config_kv_line(ui, "avg ttft", &format_duration(ttft), false, c);
                    }
                    config_kv_line(ui, "duration", &format_duration(stats.total_duration_ms), false, c);
                    if !stats.models_used.is_empty() {
                        config_kv_line(ui, "models", &stats.models_used.join(", "), false, c);
                    }
                    if stats.has_estimated {
                        ui.add_space(6.0);
                        ui.label(
                            RichText::new(s.stats_estimated_footnote)
                                .font(font_tiny())
                                .color(c.faint),
                        );
                    }
                });
        });
}

fn picker_row(
    ui: &mut Ui,
    label: &str,
    selected: bool,
    accent_label: bool,
    c: TermColors,
) -> egui::Response {
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 38.0), Sense::click());
    if selected || resp.hovered() {
        ui.painter().rect_filled(rect, Rounding::ZERO, c.raised);
    }
    if selected {
        ui.painter().text(
            Pos2::new(rect.left() + 14.0, rect.center().y),
            egui::Align2::LEFT_CENTER,
            "▌",
            font_body(),
            c.accent,
        );
    }
    ui.painter().text(
        Pos2::new(rect.left() + 34.0, rect.center().y),
        egui::Align2::LEFT_CENTER,
        label,
        font_body(),
        if selected || accent_label { c.accent } else { c.text },
    );
    resp.on_hover_cursor(CursorIcon::PointingHand)
}

fn config_kv_line(ui: &mut Ui, key: &str, value: &str, problem: bool, c: TermColors) {
    ui.horizontal(|ui| {
        ui.add_sized(
            Vec2::new(92.0, 20.0),
            egui::Label::new(RichText::new(key).font(font_small()).color(c.dim)),
        );
        ui.label(
            RichText::new(value)
                .font(font_small())
                .color(if problem { c.danger } else { c.text }),
        );
    });
}

fn metric_detail_row(ui: &mut Ui, key: &str, value: &str, c: TermColors) {
    ui.horizontal(|ui| {
        ui.add_sized(
            Vec2::new(66.0, 17.0),
            egui::Label::new(RichText::new(key).font(font_tiny()).color(c.faint)),
        );
        ui.label(RichText::new(value).font(font_tiny()).color(c.dim));
    });
}

fn term_text_field(
    ui: &mut Ui,
    label: &str,
    value: &mut String,
    placeholder: &str,
    password: bool,
    c: TermColors,
) -> bool {
    ui.label(RichText::new(label).font(font_tiny()).color(c.dim));
    ui.add_space(4.0);
    term_input_box(ui, value, placeholder, password, c)
}

fn term_input_box(
    ui: &mut Ui,
    value: &mut String,
    placeholder: &str,
    password: bool,
    c: TermColors,
) -> bool {
    let mut changed = false;
    Frame::none()
        .fill(c.code_bg)
        .stroke(Stroke::new(1.0_f32, c.line))
        .rounding(Rounding::same(3.0))
        .inner_margin(Margin::symmetric(10.0, 7.0))
        .show(ui, |ui| {
            let resp = ui.add_sized(
                Vec2::new(ui.available_width(), 22.0),
                TextEdit::singleline(value)
                    .font(font_body())
                    .text_color(c.text)
                    .hint_text(RichText::new(placeholder).color(c.faint))
                    .password(password)
                    .frame(false),
            );
            changed = resp.changed();
        });
    changed
}

fn toggle_row(
    ui: &mut Ui,
    key: &str,
    desc: &str,
    val: &mut bool,
    c: TermColors,
    s: &'static Strings,
) {
    ui.horizontal(|ui| {
        ui.vertical(|ui| {
            ui.label(RichText::new(key).font(font_tiny()).color(c.dim));
            ui.label(RichText::new(desc).font(font_small()).color(c.text));
        });
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            if term_token(ui, s.off, !*val, c).clicked() {
                *val = false;
            }
            if term_token(ui, s.on, *val, c).clicked() {
                *val = true;
            }
        });
    });
}

fn format_mmdd_hhmm(ts_ms: i64) -> String {
    Local
        .timestamp_millis_opt(ts_ms)
        .single()
        .map(|dt| dt.format("%m/%d %H:%M").to_string())
        .unwrap_or_default()
}

fn format_hhmm(ts_ms: i64) -> String {
    Local
        .timestamp_millis_opt(ts_ms)
        .single()
        .map(|dt| dt.format("%H:%M").to_string())
        .unwrap_or_default()
}

fn truncate_chars(s: &str, max: usize) -> String {
    let chars: Vec<char> = s.chars().collect();
    if chars.len() <= max {
        s.to_string()
    } else {
        let head: String = chars.into_iter().take(max).collect();
        format!("{head}…")
    }
}
