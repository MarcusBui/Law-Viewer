package vn.lawviewer

import android.util.Base64
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * Hỏi Gemini đọc hộ 1 trang luật — thay luồng "Nhờ Muse đọc hộ" (share thủ
 * công qua chat) từ 02/12/2026 theo yêu cầu user: bấm nút là app tự gửi ảnh
 * trang đang xem tới API Gemini và tự lấy kết quả về hiển thị, không cần
 * share qua chat rồi paste lại nữa.
 *
 * - Cần key API Gemini của user (nhập 1 lần trong app, lưu trên máy, không
 *   gửi đi đâu khác ngoài API của Google — xem LawViewModel).
 * - Chỉ gửi đúng 1 trang PDF đang xem (ảnh PNG, như luồng Muse cũ).
 * - Cần mạng. Kết quả Gemini trả về là text thường — app parse lại bằng
 *   OutlineParser và chỉ ghi vào Room khi user xem preview rồi bấm Lưu
 *   (giống luồng paste cũ, xem LawViewModel.saveGeminiResult).
 * - Model mặc định: gemini-3.8-flash (Google dặn dùng model này thay cho
 *   gemini-2.0-flash đã tắt — xem lỗi 404 ngày 02/12/2026; model nhanh,
 *   đọc được ảnh + tiếng Việt).
 * - Không thêm thư viện nào: HttpURLConnection (đã dùng ở TesseractOcrEngine)
 *   + org.json (có sẵn trên Android).
 */

const val GEMINI_MODEL = "gemini-3.8-flash"
private const val GEMINI_API_URL =
    "https://generativelanguage.googleapis.com/v1beta/models/$GEMINI_MODEL:generateContent"

/** Prompt gửi kèm ảnh — hướng dẫn Gemini trả text mà OutlineParser dùng lại được. */
fun geminiPrompt(docTitle: String, pageNumber: Int): String = """
Nhờ bạn đọc hộ trang $pageNumber của văn bản luật "$docTitle" trong ảnh này.

Yêu cầu:
- Ghi lại ĐÚNG từng chữ trong ảnh, không tóm tắt, không diễn giải lại.
- Giữ nguyên cấu trúc đề mục, mỗi đề mục một dòng, đúng định dạng sau:
  Phần thứ nhất
  NHỮNG QUY ĐỊNH CHUNG
  Chương I
  ĐIỀU KHOẢN CƠ BẢN
  Điều 1. Nhiệm vụ của Bộ luật Hình sự
  Điều 2. Cơ sở của trách nhiệm hình sự
- Chữ nào mờ, đọc không chắc thì ghi [?] ngay sau chữ đó, không đoán bừa.
- Chỉ trả lại text thường, không dùng bảng, không dùng markdown.
""".trimIndent()

object GeminiClient {
    /**
     * Gọi API Gemini với ảnh PNG 1 trang + prompt. Trả text Gemini đọc
     * được, hoặc lỗi tiếng Việt (key sai, hết quota, mất mạng...).
     * Gọi từ luồng IO (hàm này chặn luồng gọi).
     * Lỗi 503 (quá tải) / 429 (hết lượt) là tạm thời — tự thử lại tối đa
     * 3 lần, nghỉ 5s rồi 15s giữa các lần, đúng như Google dặn
     * "try again later" (gặp lỗi này ngày 02/12/2026 với gemini-3.8-flash).
     */
    fun askGemini(apiKey: String, pngFile: File, docTitle: String, pageNumber: Int): Result<String> {
        return try {
            val pngBase64 = Base64.encodeToString(pngFile.readBytes(), Base64.NO_WRAP)
            val body = JSONObject().apply {
                put("contents", org.json.JSONArray().put(
                    JSONObject().put("parts", org.json.JSONArray()
                        .put(JSONObject().put("text", geminiPrompt(docTitle, pageNumber)))
                        .put(JSONObject().put("inline_data", JSONObject()
                            .put("mime_type", "image/png")
                            .put("data", pngBase64)))
                    )
                ))
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.1)
                    put("maxOutputTokens", 8192)
                })
            }
            val bodyBytes = body.toString().toByteArray(Charsets.UTF_8)
            var lastCode = 0
            var lastText = ""
            for (attempt in 1..3) {
                val (code, text) = postOnce(apiKey, bodyBytes)
                lastCode = code
                lastText = text
                if (code == HttpURLConnection.HTTP_OK) {
                    return parseGeminiResponse(text)
                }
                if ((code == 503 || code == 429) && attempt < 3) {
                    Thread.sleep(if (attempt == 1) 5_000L else 15_000L)
                    continue
                }
                return Result.failure(Exception(geminiErrorMessage(code, text)))
            }
            Result.failure(Exception(geminiErrorMessage(lastCode, lastText)))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Không gọi được Gemini (kiểm tra mạng)."))
        }
    }

    /** Một lần POST tới API Gemini — trả mã HTTP + nội dung trả về. */
    private fun postOnce(apiKey: String, bodyBytes: ByteArray): Pair<Int, String> {
        val conn = (URL("$GEMINI_API_URL?key=$apiKey").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 30_000
            readTimeout = 120_000
            doOutput = true
        }
        conn.outputStream.use { it.write(bodyBytes) }
        val code = conn.responseCode
        val text = if (code == HttpURLConnection.HTTP_OK) {
            conn.inputStream.bufferedReader().use { it.readText() }
        } else {
            conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
        }
        conn.disconnect()
        return code to text
    }

    /**
     * Lấy text từ JSON Gemini trả về. Tách riêng để test được không cần mạng.
     * Định dạng: {"candidates": [{"content": {"parts": [{"text": "..."}]}}]}.
     */
    fun parseGeminiResponse(jsonText: String): Result<String> {
        return try {
            val root = JSONObject(jsonText)
            val candidates = root.optJSONArray("candidates")
                ?: return Result.failure(Exception("Gemini không trả về kết quả nào."))
            if (candidates.length() == 0) {
                return Result.failure(Exception("Gemini không trả về kết quả nào."))
            }
            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")?.optJSONArray("parts")
            val sb = StringBuilder()
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    sb.append(parts.getJSONObject(i).optString("text", ""))
                }
            }
            val text = sb.toString().trim()
            if (text.isEmpty()) Result.failure(Exception("Gemini trả về kết quả rỗng."))
            else Result.success(text)
        } catch (e: Exception) {
            Result.failure(Exception("Không đọc được kết quả Gemini trả về."))
        }
    }

    private fun geminiErrorMessage(code: Int, body: String): String {
        val apiMsg = try {
            JSONObject(body).optJSONObject("error")?.optString("message", "") ?: ""
        } catch (e: Exception) {
            ""
        }
        return when (code) {
            400, 401, 403 -> "Key Gemini không đúng hoặc chưa bật API. Kiểm tra lại key (bấm \"Đổi key\")."
            429 -> "Gemini báo hết lượt (quota). Đợi một lúc rồi thử lại."
            503 -> "Gemini đang quá tải, app đã thử lại 3 lần vẫn chưa được. Đợi ít phút rồi bấm lại nhé."
            else -> if (apiMsg.isNotEmpty()) "Gemini báo lỗi (mã $code): $apiMsg"
            else "Gemini báo lỗi (mã $code)."
        }
    }
}
