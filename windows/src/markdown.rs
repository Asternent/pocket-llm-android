#[derive(Debug, Clone, PartialEq, Eq)]
pub enum MarkdownBlock {
    Heading { level: usize, text: String },
    Paragraph(String),
    CodeBlock { language: String, code: String, is_closed: bool },
    BulletItem { marker: String, text: String },
    Quote(String),
    HorizontalRule,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum InlineSpan {
    Plain(String),
    Bold(String),
    Italic(String),
    Strike(String),
    Code(String),
    Link { label: String, url: String },
}

pub fn parse_markdown(input: &str) -> Vec<MarkdownBlock> {
    if input.is_empty() {
        return Vec::new();
    }
    let normalized = input.replace("\r\n", "\n");
    let lines: Vec<&str> = normalized.split('\n').collect();
    let mut blocks = Vec::new();
    let mut para: Vec<&str> = Vec::new();

    let flush_para = |para: &mut Vec<&str>, blocks: &mut Vec<MarkdownBlock>| {
        if !para.is_empty() {
            blocks.push(MarkdownBlock::Paragraph(para.join("\n")));
            para.clear();
        }
    };

    let mut i = 0;
    while i < lines.len() {
        let line = lines[i];
        let trimmed = line.trim();

        if let Some(rest) = trimmed.strip_prefix("```") {
            flush_para(&mut para, &mut blocks);
            let language = rest.trim().to_string();
            let mut code_lines = Vec::new();
            let mut closed = false;
            i += 1;
            while i < lines.len() {
                if lines[i].trim().starts_with("```") {
                    closed = true;
                    i += 1;
                    break;
                }
                code_lines.push(lines[i]);
                i += 1;
            }
            blocks.push(MarkdownBlock::CodeBlock {
                language,
                code: code_lines.join("\n"),
                is_closed: closed,
            });
            continue;
        }

        if trimmed.is_empty() {
            flush_para(&mut para, &mut blocks);
            i += 1;
            continue;
        }

        if is_horizontal_rule(trimmed) {
            flush_para(&mut para, &mut blocks);
            blocks.push(MarkdownBlock::HorizontalRule);
            i += 1;
            continue;
        }

        if let Some((level, text)) = parse_heading(trimmed) {
            flush_para(&mut para, &mut blocks);
            blocks.push(MarkdownBlock::Heading { level, text });
            i += 1;
            continue;
        }

        if trimmed.starts_with('>') {
            flush_para(&mut para, &mut blocks);
            let mut q = Vec::new();
            while i < lines.len() && lines[i].trim().starts_with('>') {
                q.push(lines[i].trim().trim_start_matches('>').trim_start());
                i += 1;
            }
            blocks.push(MarkdownBlock::Quote(q.join("\n")));
            continue;
        }

        if let Some(rest) = parse_unordered_item(trimmed) {
            flush_para(&mut para, &mut blocks);
            blocks.push(MarkdownBlock::BulletItem {
                marker: "-".to_string(),
                text: rest.to_string(),
            });
            i += 1;
            continue;
        }

        if let Some((marker, rest)) = parse_ordered_item(trimmed) {
            flush_para(&mut para, &mut blocks);
            blocks.push(MarkdownBlock::BulletItem {
                marker,
                text: rest.to_string(),
            });
            i += 1;
            continue;
        }

        para.push(line);
        i += 1;
    }

    flush_para(&mut para, &mut blocks);
    blocks
}

pub fn parse_inline(text: &str) -> Vec<InlineSpan> {
    let chars: Vec<char> = text.chars().collect();
    let n = chars.len();
    let mut out = Vec::new();
    let mut plain = String::new();
    let mut i = 0;

    let flush_plain = |plain: &mut String, out: &mut Vec<InlineSpan>| {
        if !plain.is_empty() {
            out.push(InlineSpan::Plain(std::mem::take(plain)));
        }
    };

    while i < n {
        if chars[i] == '`' {
            if let Some(end) = find_char(&chars, '`', i + 1) {
                if end > i + 1 {
                    flush_plain(&mut plain, &mut out);
                    out.push(InlineSpan::Code(chars[i + 1..end].iter().collect()));
                    i = end + 1;
                    continue;
                }
            }
        }
        if i + 1 < n && chars[i] == '*' && chars[i + 1] == '*' {
            if let Some(end) = find_pair(&chars, '*', '*', i + 2) {
                if end > i + 2 {
                    flush_plain(&mut plain, &mut out);
                    out.push(InlineSpan::Bold(chars[i + 2..end].iter().collect()));
                    i = end + 2;
                    continue;
                }
            }
        }
        if i + 1 < n && chars[i] == '~' && chars[i + 1] == '~' {
            if let Some(end) = find_pair(&chars, '~', '~', i + 2) {
                if end > i + 2 {
                    flush_plain(&mut plain, &mut out);
                    out.push(InlineSpan::Strike(chars[i + 2..end].iter().collect()));
                    i = end + 2;
                    continue;
                }
            }
        }
        if chars[i] == '*' && i + 1 < n && chars[i + 1] != ' ' && chars[i + 1] != '*' {
            if let Some(end) = find_char(&chars, '*', i + 1) {
                if end > i + 1 && chars[end - 1] != ' ' {
                    flush_plain(&mut plain, &mut out);
                    out.push(InlineSpan::Italic(chars[i + 1..end].iter().collect()));
                    i = end + 1;
                    continue;
                }
            }
        }
        if chars[i] == '[' {
            if let Some(close_b) = find_char(&chars, ']', i + 1) {
                if close_b > i + 1 && close_b + 1 < n && chars[close_b + 1] == '(' {
                    if let Some(close_p) = find_char(&chars, ')', close_b + 2) {
                        if close_p > close_b + 2 {
                            let url: String = chars[close_b + 2..close_p].iter().collect();
                            let trimmed_url = url.trim();
                            if trimmed_url.starts_with("http://") || trimmed_url.starts_with("https://") {
                                flush_plain(&mut plain, &mut out);
                                out.push(InlineSpan::Link {
                                    label: chars[i + 1..close_b].iter().collect(),
                                    url: trimmed_url.to_string(),
                                });
                                i = close_p + 1;
                                continue;
                            }
                        }
                    }
                }
            }
        }
        plain.push(chars[i]);
        i += 1;
    }

    flush_plain(&mut plain, &mut out);
    out
}

fn find_char(chars: &[char], target: char, start: usize) -> Option<usize> {
    (start..chars.len()).find(|&idx| chars[idx] == target)
}

fn find_pair(chars: &[char], a: char, b: char, start: usize) -> Option<usize> {
    (start..chars.len().saturating_sub(1)).find(|&idx| chars[idx] == a && chars[idx + 1] == b)
}

fn is_horizontal_rule(s: &str) -> bool {
    let non_space: Vec<char> = s.chars().filter(|c| !c.is_whitespace()).collect();
    if non_space.len() < 3 {
        return false;
    }
    let first = non_space[0];
    matches!(first, '-' | '*' | '_') && non_space.iter().all(|&c| c == first)
}

fn parse_heading(s: &str) -> Option<(usize, String)> {
    let hashes = s.chars().take_while(|&c| c == '#').count();
    if (1..=4).contains(&hashes) {
        let rest = &s[hashes..];
        if let Some(after_space) = rest.strip_prefix(' ') {
            return Some((hashes, after_space.trim().to_string()));
        }
    }
    None
}

fn parse_unordered_item(s: &str) -> Option<&str> {
    s.strip_prefix("- ")
        .or_else(|| s.strip_prefix("* "))
        .or_else(|| s.strip_prefix("+ "))
}

fn parse_ordered_item(s: &str) -> Option<(String, &str)> {
    let dot = s.find(". ")?;
    let num = &s[..dot];
    if !num.is_empty() && num.chars().all(|c| c.is_ascii_digit()) {
        Some((format!("{num}."), &s[dot + 2..]))
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_blocks_and_unclosed_code_fence() {
        let md = "## 範例\n- 一\n```rust\nfn main() {}";
        let blocks = parse_markdown(md);
        assert_eq!(blocks.len(), 3);
        assert_eq!(
            blocks[0],
            MarkdownBlock::Heading {
                level: 2,
                text: "範例".to_string()
            }
        );
        assert_eq!(
            blocks[2],
            MarkdownBlock::CodeBlock {
                language: "rust".to_string(),
                code: "fn main() {}".to_string(),
                is_closed: false
            }
        );
    }
}
