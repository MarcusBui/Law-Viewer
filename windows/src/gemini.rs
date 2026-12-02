//! Hỏi Gemini đọc hộ 1 trang luật — port của bản Android
//! (`GeminiClient.kt`) sang Rust, theo yêu cầu user 02/12/2026: bấm nút
//! là app tự gửi ảnh trang đang xem tới API Gemini và tự lấy kết quả về
//! hiển thị, không cần share qua chat rồi paste lại nữa (luồng Muse thủ
//! công vẫn giữ cho trường hợp không có mạng/key).
//!
//! - Cần key API Gemini của user (nhập 1 lần trong app, lưu trên máy,
//!   không gửi đi đâu khác ngoài API của Google — xem `app.rs`).
//! - Chỉ gửi đúng 1 trang PDF đang xem (ảnh PNG, như luồng Muse cũ).
//! - Cần mạng. Kết quả Gemini trả về là text thường — app parse lại bằng
//!   `muse_assist::preview_imported` và chỉ ghi vào cache khi user xem
//!   preview rồi bấm Lưu (giống luồng paste cũ).
//! - Model mặc định: gemini-3.8-flash (Google dặn dùng model này thay cho
//!   gemini-2.0-flash đã tắt — xem lỗi 404 ngày 02/12/2026). Model dự phòng
//!   khi model chính quá tải hoặc trả lời quá chậm: gemini-3.5-flash-lite.
//! - HTTP sync bằng ureq (chạy trên thread riêng, không đóng băng UI) +
//!   serde_json (không thêm thư viện nào khác).

use std::time::Duration;

/// Model chính — Google khuyên dùng thay cho gemini-2.0-flash đã tắt.
pub const GEMINI_MODEL: &str = "gemini-3.8-flash";
/// Model dự phòng khi model chính quá tải hoặc trả lời quá chậm.
pub const GEMINI_FALLBACK_MODEL: &str = "gemini-3.5-flash-lite";

fn gemini_api_url(model: &str) -> String {
    format!("https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent")
}

/// Prompt gửi kèm ảnh — hướng dẫn Gemini trả text mà parser dùng lại được.
/// Giữ nguyên text bản Android (`geminiPrompt`).
pub fn gemini_prompt(doc_title: &str, page_number: usize) -> String {
    format!(
        "Nhờ bạn đọc hộ trang {page_number} của văn bản luật \"{doc_title}\" trong ảnh này.\n\
        \n\
        Yêu cầu:\n\
        - Ghi lại ĐÚNG từng chữ trong ảnh, không tóm tắt, không diễn giải lại.\n\
        - Giữ nguyên cấu trúc đề mục, mỗi đề mục một dòng, đúng định dạng sau:\n\
        \u{20} Phần thứ nhất\n\
        \u{20} NHỮNG QUY ĐỊNH CHUNG\n\
        \u{20} Chương I\n\
        \u{20} ĐIỀU KHOẢN CƠ BẢN\n\
        \u{20} Điều 1. Nhiệm vụ của Bộ luật Hình sự\n\
        \u{20} Điều 2. Cơ sở của trách nhiệm hình sự\n\
        - Chữ nào mờ, đọc không chắc thì ghi [?] ngay sau chữ đó, không đoán bừa.\n\
        - Chỉ trả lại text thường, không dùng bảng, không dùng markdown."
    )
}

/// Kết quả 1 lần gọi Gemini trả về cho luồng UI (qua channel).
pub enum GeminiOutcome {
    Done(String),
    Failed(String),
}

enum PostError {
    /// Lỗi tạm thời (503/429/time-out/mất mạng): thử lại được.
    Retryable(String),
    /// Lỗi hẳn (400/401/403...): không thử lại.
    Fatal(String),
}

/// Gọi API Gemini với ảnh PNG 1 trang + prompt. Trả text Gemini đọc
/// được, hoặc lỗi tiếng Việt (key sai, hết quota, mất mạng...).
/// Chặn luồng gọi — gọi từ thread riêng (xem `app.rs`).
/// Lỗi tạm thời (503 quá tải / 429 hết lượt / hết thời gian chờ) thì tự
/// thử lại: mỗi model tối đa 2 lần, nghỉ 5s giữa các lần. Hết lượt thử
/// ở model chính thì chuyển sang model dự phòng gemini-3.5-flash-lite.
pub fn ask_gemini(api_key: &str, png_bytes: &[u8], doc_title: &str, page_number: usize) -> Result<String, String> {
    let body = request_body(png_bytes, doc_title, page_number);
    let mut last_err: Option<String> = None;
    for model in [GEMINI_MODEL, GEMINI_FALLBACK_MODEL] {
        for attempt in 1..=2 {
            match post_once(api_key, model, &body) {
                Ok(text) => return parse_gemini_response(&text),
                Err(PostError::Retryable(msg)) => {
                    last_err = Some(msg);
                }
                Err(PostError::Fatal(msg)) => return Err(msg),
            }
            if attempt < 2 {
                std::thread::sleep(Duration::from_secs(5));
            }
        }
    }
    Err(last_err.unwrap_or_else(|| "Không gọi được Gemini.".to_string()))
}

fn request_body(png_bytes: &[u8], doc_title: &str, page_number: usize) -> Vec<u8> {
    use base64::Engine;
    let b64 = base64::engine::general_purpose::STANDARD.encode(png_bytes);
    let v = serde_json::json!({
        "contents": [{ "parts": [
            { "text": gemini_prompt(doc_title, page_number) },
            { "inline_data": { "mime_type": "image/png", "data": b64 } }
        ]}],
        "generationConfig": { "temperature": 0.1, "maxOutputTokens": 8192 }
    });
    serde_json::to_vec(&v).unwrap_or_default()
}

/// Một lần POST tới API Gemini — Ok là nội dung JSON trả về (HTTP 200),
/// Err phân biệt lỗi thử lại được / lỗi hẳn.
fn post_once(api_key: &str, model: &str, body: &[u8]) -> Result<String, PostError> {
    let url = format!("{}?key={}", gemini_api_url(model), api_key);
    // Time-out đặt ở Agent (ureq 2 không có timeout_connect/timeout_read
    // trên Request): nối 20s, đọc 60s — như bản Android.
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(20))
        .timeout_read(Duration::from_secs(60))
        .build();
    let resp = agent
        .post(&url)
        .set("Content-Type", "application/json")
        .send_bytes(body);
    match resp {
        Ok(r) => r
            .into_string()
            .map_err(|e| PostError::Retryable(e.to_string())),
        Err(ureq::Error::Status(code, r)) => {
            let text = r.into_string().unwrap_or_default();
            let msg = gemini_error_message(code, &text);
            if code == 503 || code == 429 {
                Err(PostError::Retryable(msg))
            } else {
                Err(PostError::Fatal(msg))
            }
        }
        Err(ureq::Error::Transport(t)) => {
            if is_timeout(&t) {
                Err(PostError::Retryable(
                    "Gemini trả lời quá chậm (hết 60 giây chờ).".to_string(),
                ))
            } else {
                let m = t.to_string();
                Err(PostError::Retryable(if m.is_empty() {
                    "Không gọi được Gemini (kiểm tra mạng).".to_string()
                } else {
                    m
                }))
            }
        }
    }
}

/// Có phải lỗi hết thời gian chờ? ureq 2 đưa time-out về
/// `io::ErrorKind::TimedOut` trong chuỗi source của Transport.
fn is_timeout(t: &ureq::Transport) -> bool {
    let mut cur: Option<&dyn std::error::Error> = Some(t);
    while let Some(e) = cur {
        if let Some(io) = e.downcast_ref::<std::io::Error>() {
            if io.kind() == std::io::ErrorKind::TimedOut {
                return true;
            }
        }
        cur = e.source();
    }
    false
}

/// Lấy text từ JSON Gemini trả về. Tách riêng để test được không cần mạng.
/// Định dạng: {"candidates": [{"content": {"parts": [{"text": "..."}]}}]}.
pub fn parse_gemini_response(json_text: &str) -> Result<String, String> {
    let root: serde_json::Value = serde_json::from_str(json_text)
        .map_err(|_| "Không đọc được kết quả Gemini trả về.".to_string())?;
    let candidates = root
        .get("candidates")
        .and_then(|c| c.as_array())
        .ok_or_else(|| "Gemini không trả về kết quả nào.".to_string())?;
    if candidates.is_empty() {
        return Err("Gemini không trả về kết quả nào.".to_string());
    }
    let mut out = String::new();
    if let Some(parts) = candidates[0]
        .get("content")
        .and_then(|c| c.get("parts"))
        .and_then(|p| p.as_array())
    {
        for part in parts {
            if let Some(t) = part.get("text").and_then(|t| t.as_str()) {
                out.push_str(t);
            }
        }
    }
    let text = out.trim().to_string();
    if text.is_empty() {
        Err("Gemini trả về kết quả rỗng.".to_string())
    } else {
        Ok(text)
    }
}

fn gemini_error_message(code: u16, body: &str) -> String {
    let api_msg = serde_json::from_str::<serde_json::Value>(body)
        .ok()
        .and_then(|v| {
            v.get("error")
                .and_then(|e| e.get("message"))
                .and_then(|m| m.as_str())
                .map(|s| s.to_string())
        })
        .unwrap_or_default();
    match code {
        400 | 401 | 403 => {
            "Key Gemini không đúng hoặc chưa bật API. Kiểm tra lại key (bấm \"Đổi key\").".to_string()
        }
        429 => "Gemini báo hết lượt (quota). Đợi một lúc rồi thử lại.".to_string(),
        503 => "Gemini đang quá tải. Đợi ít phút rồi bấm lại nhé.".to_string(),
        _ => {
            if api_msg.is_empty() {
                format!("Gemini báo lỗi (mã {code}).")
            } else {
                format!("Gemini báo lỗi (mã {code}): {api_msg}")
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_gemini_response_lay_text_tu_json() {
        let json = r#"{"candidates": [{"content": {"parts": [
            {"text": "Điều 1. Phạm vi điều chỉnh\n"},
            {"text": "Nội dung điều 1."}
        ]}}]}"#;
        let res = parse_gemini_response(json);
        assert!(res.is_ok());
        assert_eq!(res.unwrap(), "Điều 1. Phạm vi điều chỉnh\nNội dung điều 1.");
    }

    #[test]
    fn parse_gemini_response_khong_co_candidates_thi_loi() {
        assert!(parse_gemini_response("{}").is_err());
        assert!(parse_gemini_response(r#"{"candidates": []}"#).is_err());
        assert!(parse_gemini_response("khong phai json").is_err());
    }

    #[test]
    fn parse_gemini_response_rong_thi_loi() {
        let json = r#"{"candidates": [{"content": {"parts": [{"text": "   "}]}}]}"#;
        assert!(parse_gemini_response(json).is_err());
    }

    #[test]
    fn gemini_error_message_phan_loai() {
        assert!(gemini_error_message(401, "").contains("Key Gemini"));
        assert!(gemini_error_message(503, "").contains("quá tải"));
        assert!(gemini_error_message(429, "").contains("quota"));
        let m = gemini_error_message(
            404,
            r#"{"error": {"message": "This model is no longer available."}}"#,
        );
        assert!(m.contains("404") && m.contains("no longer available"));
    }

    #[test]
    fn gemini_prompt_co_dung_dan() {
        let p = gemini_prompt("Bộ luật Hình sự", 3);
        assert!(p.contains("trang 3"));
        assert!(p.contains("Bộ luật Hình sự"));
        assert!(p.contains("Điều 1. Nhiệm vụ"));
        assert!(p.contains("[?]"));
    }
}
