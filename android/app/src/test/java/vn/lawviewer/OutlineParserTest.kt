package vn.lawviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Test vàng cho OutlineParser — đúng text mẫu BLHS trong ảnh user gửi
 * (VBHN 01/VBHN-VPQH, Bộ luật Hình sự 100/2015/QH13).
 * Parser này phải cho kết quả GIỐNG HỆT bản Windows trên cùng text.
 */
class OutlineParserTest {

    private val blhsSample = """
        VĂN PHÒNG QUỐC HỘI
        CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
        Độc lập - Tự do - Hạnh phúc
        Số: 01/VBHN-VPQH
        Hà Nội, ngày 10 tháng 07 năm 2017
        BỘ LUẬT HÌNH SỰ
        Phần thứ nhất
        NHỮNG QUY ĐỊNH CHUNG
        Chương I
        ĐIỀU KHOẢN CƠ BẢN
        Điều 1. Nhiệm vụ của Bộ luật Hình sự
        Bộ luật Hình sự có nhiệm vụ bảo vệ chủ quyền quốc gia...
        Điều 2. Cơ sở của trách nhiệm hình sự
        Điều 3. Nguyên tắc xử lý
    """.trimIndent()

    @Test
    fun blhsSample_parsesPreamble1Phan1Chuong3Dieu() {
        val nodes = OutlineParser.parseOutline(blhsSample)
        assertEquals(6, nodes.size)
        // Nút đầu là phần mở đầu (quốc hiệu, tiêu ngữ, số, ngày, tên văn bản).
        assertEquals(0, nodes[0].level)
        assertEquals("Mở đầu", nodes[0].title)
        assertEquals(1, nodes.count { it.level == 1 })
        assertEquals(1, nodes.count { it.level == 2 })
        assertEquals(3, nodes.count { it.level == 4 })

        val phan = nodes[1]
        assertEquals(1, phan.level)
        assertEquals("1", phan.number)
        assertEquals("NHỮNG QUY ĐỊNH CHUNG", phan.title)

        val chuong = nodes[2]
        assertEquals(2, chuong.level)
        assertEquals("I", chuong.number)
        assertEquals("ĐIỀU KHOẢN CƠ BẢN", chuong.title)

        assertEquals("1", nodes[3].number)
        assertEquals("Nhiệm vụ của Bộ luật Hình sự", nodes[3].title)
        assertEquals("2", nodes[4].number)
        assertEquals("Cơ sở của trách nhiệm hình sự", nodes[4].title)
        assertEquals("3", nodes[5].number)
        assertEquals("Nguyên tắc xử lý", nodes[5].title)
    }

    @Test
    fun dieuVariants_uppercaseAndLetterSuffix() {
        val text = """
            ĐIỀU 1. Nhiệm vụ của Bộ luật Hình sự
            Điều 1a. Phạm vi áp dụng
            Điều 22. Phòng vệ chính đáng
        """.trimIndent()
        val nodes = OutlineParser.parseOutline(text)
        assertEquals(3, nodes.size)
        assertEquals("1", nodes[0].number)
        assertEquals("1a", nodes[1].number)
        assertEquals("22", nodes[2].number)
        assertTrue(nodes.all { it.level == 4 })
    }

    @Test
    fun headerFooterLines_doNotBecomeNodes() {
        val text = """
            VĂN PHÒNG QUỐC HỘI
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Số: 01/VBHN-VPQH
            Hà Nội, ngày 10 tháng 07 năm 2017
            Điều 1. Nhiệm vụ của Bộ luật Hình sự
        """.trimIndent()
        val nodes = OutlineParser.parseOutline(text)
        // Đầu văn bản là phần mở đầu (level 0), không phải đề mục Phần/Chương.
        assertEquals(2, nodes.size)
        assertEquals(0, nodes[0].level)
        assertEquals("Mở đầu", nodes[0].title)
        assertEquals(4, nodes[1].level)
        assertEquals("1", nodes[1].number)
    }

    @Test
    fun mucAndSplitTitle() {
        val text = """
            Chương II
            HIỆU LỰC CỦA BỘ LUẬT HÌNH SỰ
            Mục 1. Hiệu lực theo thời gian
            Điều 5.
            Hiệu lực của Bộ luật Hình sự
        """.trimIndent()
        val nodes = OutlineParser.parseOutline(text)
        assertEquals(3, nodes.size)
        assertEquals(2, nodes[0].level)
        assertEquals(3, nodes[1].level)
        assertEquals("1", nodes[1].number)
        assertEquals(4, nodes[2].level)
        assertEquals("Hiệu lực của Bộ luật Hình sự", nodes[2].title)
    }

    @Test
    fun sectionBodies_splitByNextNode() {
        val nodes = OutlineParser.parseOutline(blhsSample)
        val bodies = OutlineParser.sectionBodies(blhsSample, nodes)
        assertEquals(nodes.size, bodies.size)
        // Thân phần mở đầu GIỮ quốc hiệu, tiêu ngữ, số, ngày, tên văn bản.
        assertTrue(bodies[0].contains("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM"))
        assertTrue(bodies[0].contains("Độc lập - Tự do - Hạnh phúc"))
        assertTrue(bodies[0].contains("BỘ LUẬT HÌNH SỰ"))
        // Thân Phần/Chương chỉ có dòng tiêu đề → bỏ hết (Phần "thứ nhất" khớp
        // nút số 1 dù displayTitle ghi "Phần thứ 1. ...").
        assertTrue(bodies[1].isEmpty())
        assertTrue(bodies[2].isEmpty())
        assertTrue(bodies[3].contains("Bộ luật Hình sự có nhiệm vụ"))
        // Thân Điều 2 KHÔNG còn dòng tiêu đề: viewer đã hiển thị displayTitle
        // làm tiêu đề in đậm, giữ lại sẽ lặp 2 lần (xấu, như NQ 04.2025).
        assertTrue(!bodies[4].contains("Điều 2."))
    }

    @Test
    fun sectionBodies_dropsTwoLineHeading() {
        // Tiêu đề Điều 2 của Nghị quyết 04/2025/NQ-HĐTP trải 2 dòng trong PDF.
        val text = """
            Điều 2. Về các tình tiết giảm nhẹ trách nhiệm hình sự quy định tại
            khoản 1 Điều 51 của Bộ luật Hình sự
            1. “Người phạm tội đã ngăn chặn hoặc làm giảm bớt tác hại của tội phạm”
            Điều 3. Về tình tiết tăng nặng
            Nội dung Điều 3.
        """.trimIndent()
        val nodes = OutlineParser.parseOutline(text)
        assertEquals(2, nodes.size)
        val bodies = OutlineParser.sectionBodies(text, nodes)
        assertTrue(bodies[0].startsWith("1. “Người phạm tội"))
        assertTrue(!bodies[0].contains("khoản 1 Điều 51"))
        assertTrue(bodies[1].contains("Nội dung Điều 3."))
    }

    @Test
    fun sectionBodies_filtersPageNumbersAndCongBao() {
        // Thông tư 172.2026.TT-BCA: chân trang Công báo lọt giữa Điều 2–3,
        // số trang đứng một mình — cả 2 phải biến khỏi thân Điều.
        val text = """
            BỘ CÔNG AN
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Số: 172/2026/TT-BCA
            Hà Nội, ngày 07 tháng 10 năm 2026
            THÔNG TƯ
            Chương I. QUY ĐỊNH CHUNG
            Điều 1. Phạm vi điều chỉnh
            Nội dung điều 1.
            Điều 2. Đối tượng áp dụng
            Nội dung điều 2.
            CÔNG BÁO/SỐ 563/Ngày 26-10-2026 4
            2
            - 3 -
            Trang 5
            Nội dung tiếp theo của điều 2.
            Điều 3. Giải thích từ ngữ
            Nội dung điều 3.
        """.trimIndent()
        val nodes = OutlineParser.parseOutline(text)
        assertEquals(5, nodes.size)
        assertEquals(0, nodes[0].level)
        val bodies = OutlineParser.sectionBodies(text, nodes)
        assertEquals(5, bodies.size)
        // Phần mở đầu giữ số hiệu + tên văn bản.
        assertTrue(bodies[0].contains("Số: 172/2026/TT-BCA"))
        assertTrue(bodies[0].contains("THÔNG TƯ"))
        // Thân Điều 2 giữ nội dung thật, bỏ hết số trang + chân Công báo.
        val dieu2 = bodies[3]
        assertTrue(dieu2.contains("Nội dung điều 2."))
        assertTrue(dieu2.contains("Nội dung tiếp theo của điều 2."))
        assertTrue(!dieu2.contains("CÔNG BÁO"))
        assertTrue(!dieu2.contains("- 3 -"))
        assertTrue(!dieu2.contains("Trang 5"))
    }

    @Test
    fun titleCapitalizedAndSplitSyllableJoined() {
        // Nghị quyết 04/2025: font tách "Về" thành "v ề" viết thường.
        assertEquals("về các tình tiết", repairSplitSyllable("v ề các tình tiết"))
        assertEquals("Về các tình tiết", capitalizeTitle("về các tình tiết"))
        val nodes = OutlineParser.parseOutline(
            "Điều 2. v ề các tình tiết giảm nhẹ trách nhiệm hình sự quy định tại\n" +
                "khoản 1 Điều 51 của Bộ luật Hình sự\n" +
                "Điều 3. về tình tiết giảm nhẹ trách nhiệm hình sự quy định tại khoản 2\n" +
                "Điều 51 của Bộ luật Hình sự\n",
        )
        assertEquals(2, nodes.size)
        assertEquals(
            "Về các tình tiết giảm nhẹ trách nhiệm hình sự quy định tại khoản 1 Điều 51 của Bộ luật Hình sự",
            nodes[0].title,
        )
        // Dòng nối "Điều 51 của Bộ luật Hình sự" bắt đầu bằng chữ hoa nên
        // KHÔNG gộp vào tiêu đề (quy tắc nối chỉ gộp dòng bắt đầu chữ thường,
        // giữ giống hệt bản Windows) — nó thành dòng đầu thân Điều 3.
        assertEquals(
            "Về tình tiết giảm nhẹ trách nhiệm hình sự quy định tại khoản 2",
            nodes[1].title,
        )
        // Tiêu đề đã lưu trước bản sửa cũng sạch lúc hiển thị (không cần import lại).
        val cached = LawNode(level = 4, number = "2", title = "v ề các tình tiết", lineNo = 0)
        assertEquals("Về các tình tiết", cached.cleaned().title)
        assertEquals("Điều 2. Về các tình tiết", cached.cleaned().displayTitle)
    }

    @Test
    fun isGarbageTextLayer_detectsCanonGarbageLayer() {
        // Văn bản 4313/C09-P6: layer do máy scan Canon OCR, toàn ký tự lạ.
        val garbageLine = "BQ C0NG AN c0NG H0A xA HQr cHU NGHiA vrEr NAM j3.S0 B0 C09-P6 { | € 4O84"
        val garbage = List(10) { garbageLine }.joinToString("\n")
        assertTrue(isGarbageTextLayer(garbage))
        // Text sạch (NQ 04.2025) thì không bị nhận nhầm.
        val cleanLine = "Bộ luật Hình sự có nhiệm vụ bảo vệ chủ quyền quốc gia và trật tự an toàn xã hội."
        val clean = List(10) { cleanLine }.joinToString("\n")
        assertTrue(!isGarbageTextLayer(clean))
        // Text quá ngắn thì không kết luận (tránh nhận nhầm).
        assertTrue(!isGarbageTextLayer(garbageLine))
    }

    @Test
    fun repairDotBelow_nq04Cases() {
        // Dấu chấm dưới bị trích thành "•" rời + khoảng trắng giả (file thật NQ 04.2025).
        assertEquals("Hiệu lực thi hành", repairDotBelow("Hiê• u lư• c thi hành"))
        assertEquals("Bộ luật Hình sự", repairDotBelow("Bô•  luâ• t Hình sư•"))
        assertEquals("khoản 1 Điều 51 của Bộ luật Hình sự", repairDotBelow("khoản 1 Điều 51 của Bô•  luâ• t Hình sư•"))
        // "•" không đi sau nguyên âm thì giữ nguyên (bullet đầu dòng, phân cách).
        assertEquals("• Nội dung\n• Mục khác", repairDotBelow("• Nội dung\n• Mục khác"))
        assertEquals("a • b", repairDotBelow("a • b"))
    }

    @Test
    fun reflowBodyLines_joinsMidSentenceLines() {
        // Góp ý user 02/12/2026: dòng chưa hết câu thì nối lại thành 1 đoạn để
        // viewer căn đều được; dòng hết câu (".", ";") thì xuống dòng.
        assertEquals(
            listOf(
                "Hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự.",
                "Căn cứ Luật Tổ chức Tòa án nhân dân số 34/2024/QH15;",
            ),
            reflowBodyLines(
                listOf(
                    "Hướng dẫn áp dụng các tình tiết",
                    "giảm nhẹ trách nhiệm hình sự.",
                    "Căn cứ Luật Tổ chức",
                    "Tòa án nhân dân số 34/2024/QH15;",
                ),
            ),
        )
        // Dòng trống ngắt đoạn; dòng ngắt bằng "-" nối liền không thêm trắng.
        assertEquals(
            listOf("Luật số 81/2024-2025 có hiệu lực.", "Đoạn mới."),
            reflowBodyLines(listOf("Luật số 81/2024-", "2025 có hiệu lực.", "", "Đoạn mới.")),
        )
    }

    @Test
    fun reflowBodyLines_keepsKhoanDiemSeparate() {
        assertEquals(
            listOf(
                "1. Người phạm tội đã ngăn chặn hoặc làm giảm bớt tác hại của tội phạm.",
                "2. Người phạm tội là người có công với Nhà nước.",
                "a) Đã tự thú;",
                "b) Đã ăn năn hối cải.",
            ),
            reflowBodyLines(
                listOf(
                    "1. Người phạm tội đã ngăn chặn",
                    "hoặc làm giảm bớt tác hại của tội phạm.",
                    "2. Người phạm tội là người có công",
                    "với Nhà nước.",
                    "a) Đã tự thú;",
                    "b) Đã ăn năn hối cải.",
                ),
            ),
        )
    }

    @Test
    fun splitPreambleHeaderPair_tachDongGop2Cot() {
        // Đầu văn bản trích gộp 2 cột thành 1 dòng — tách thành (trái, phải).
        assertEquals(
            "HỘI ĐỒNG THẨM PHÁN" to "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM",
            splitPreambleHeaderPair("HỘI ĐỒNG THẨM PHÁN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM"),
        )
        assertEquals(
            "TÒA ÁN NHÂN DÂN TỐI CAO" to "Độc lập - Tự do - Hạnh phúc",
            splitPreambleHeaderPair("TÒA ÁN NHÂN DÂN TỐI CAO Độc lập - Tự do - Hạnh phúc"),
        )
        assertEquals(
            "Số: 04/2025/NQ-HĐTP" to "Hà Nội, ngày 30 tháng 9 năm 2025",
            splitPreambleHeaderPair("Số: 04/2025/NQ-HĐTP Hà Nội, ngày 30 tháng 9 năm 2025"),
        )
        // Dòng đứng một mình: quốc hiệu/tiêu ngữ/ngày thì cột phải, còn lại cột trái.
        assertEquals(
            null to "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM",
            splitPreambleHeaderPair("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM"),
        )
        assertEquals(
            null to "Hà Nội, ngày 30 tháng 9 năm 2025",
            splitPreambleHeaderPair("Hà Nội, ngày 30 tháng 9 năm 2025"),
        )
        assertEquals(
            "HỘI ĐỒNG THẨM PHÁN" to null,
            splitPreambleHeaderPair("HỘI ĐỒNG THẨM PHÁN"),
        )
        assertEquals(
            "Số: 04/2025/NQ-HĐTP" to null,
            splitPreambleHeaderPair("Số: 04/2025/NQ-HĐTP"),
        )
    }

    @Test
    fun formatPreamble_nq04HeaderHaiCot() {
        // Nghị quyết 04/2025/NQ-HĐTP: đầu văn bản trích gộp 2 cột thành 1 dòng
        // — phải xếp lại thành từng hàng 2 cột như bản gốc (trái: cơ quan +
        // "Số:", phải: quốc hiệu + tiêu ngữ + ngày), các dòng khít nhau.
        val body = """
            HỘI ĐỒNG THẨM PHÁN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            TÒA ÁN NHÂN DÂN TỐI CAO Độc lập - Tự do - Hạnh phúc
            Số: 04/2025/NQ-HĐTP Hà Nội, ngày 30 tháng 9 năm 2025
            NGHỊ QUYẾT
            Hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng
            trách nhiệm hình sự quy định tại Điều 51 và Điều 52 của Bộ luật Hình sự
            Căn cứ Luật Tổ chức Tòa án nhân dân số 34/2024/QH15 đã được sửa đổi,
            bổ sung một số điều theo Luật số 81/2025/QH15;
            Để áp dụng đúng và thống nhất quy định tại Điều 51 và Điều 52 của Bộ luật
            Hình sự số 100/2015/QH13 đã được sửa đổi, bổ sung một số điều theo Luật số
            12/2017/QH14, Luật số 59/2024/QH15 và Luật số 86/2025/QH15;
            Sau khi có ý kiến của Viện trưởng Viện kiểm sát nhân dân tối cao và Bộ trưởng
            Bộ Tư pháp;
            Hội đồng Thẩm phán Tòa án nhân dân tối cao ban hành Nghị quyết hướng dẫn
            áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng
            trách nhiệm hình sự.
        """.trimIndent()
        val pre = formatPreamble(body.lines())
        assertEquals(
            listOf(
                HeaderRow(HeaderCell("HỘI ĐỒNG THẨM PHÁN", true), HeaderCell("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", true)),
                HeaderRow(HeaderCell("TÒA ÁN NHÂN DÂN TỐI CAO", true), HeaderCell("Độc lập - Tự do - Hạnh phúc", true)),
                HeaderRow(HeaderCell("Số: 04/2025/NQ-HĐTP", false), HeaderCell("Hà Nội, ngày 30 tháng 9 năm 2025", false)),
            ),
            pre.headerRows,
        )
        assertEquals("NGHỊ QUYẾT", pre.typeLine)
        assertEquals(
            "Hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng trách nhiệm hình sự quy định tại Điều 51 và Điều 52 của Bộ luật Hình sự",
            pre.name,
        )
        assertEquals(
            listOf(
                "Căn cứ Luật Tổ chức Tòa án nhân dân số 34/2024/QH15 đã được sửa đổi, bổ sung một số điều theo Luật số 81/2025/QH15;",
                "Để áp dụng đúng và thống nhất quy định tại Điều 51 và Điều 52 của Bộ luật Hình sự số 100/2015/QH13 đã được sửa đổi, bổ sung một số điều theo Luật số 12/2017/QH14, Luật số 59/2024/QH15 và Luật số 86/2025/QH15;",
                "Sau khi có ý kiến của Viện trưởng Viện kiểm sát nhân dân tối cao và Bộ trưởng Bộ Tư pháp;",
                "Hội đồng Thẩm phán Tòa án nhân dân tối cao ban hành Nghị quyết hướng dẫn áp dụng các tình tiết giảm nhẹ trách nhiệm hình sự, các tình tiết tăng nặng trách nhiệm hình sự.",
            ),
            pre.body,
        )
    }

    @Test
    fun formatPreamble_noDocType_keepsBodyOnly() {
        // Không nhận ra loại văn bản thì không có đầu 2 cột — chỉ nối dòng.
        val pre = formatPreamble(
            listOf("Dòng đầu chưa hết", "câu nên nối lại.", "Dòng sau."),
        )
        assertEquals(PreambleContent(emptyList(), "", "", listOf("Dòng đầu chưa hết câu nên nối lại.", "Dòng sau.")), pre)
    }

    @Test
    fun formatPreamble_blhsTypeAndNameOnOneLine() {
        // VBHN 01/VBHN-VPQH: loại + tên văn bản chung 1 dòng "BỘ LUẬT HÌNH SỰ"
        // — dòng đó vẫn là dòng loại văn bản. Tiêu ngữ đứng 1 mình thì thành
        // hàng chỉ có ô phải (ô trái trống).
        val pre = formatPreamble(
            listOf(
                "VĂN PHÒNG QUỐC HỘI",
                "CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM",
                "Độc lập - Tự do - Hạnh phúc",
                "Số: 01/VBHN-VPQH",
                "Hà Nội, ngày 10 tháng 07 năm 2017",
                "BỘ LUẬT HÌNH SỰ",
            ),
        )
        assertEquals(
            listOf(
                HeaderRow(HeaderCell("VĂN PHÒNG QUỐC HỘI", true), HeaderCell("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", true)),
                HeaderRow(HeaderCell("", false), HeaderCell("Độc lập - Tự do - Hạnh phúc", true)),
                HeaderRow(HeaderCell("Số: 01/VBHN-VPQH", false), HeaderCell("Hà Nội, ngày 10 tháng 07 năm 2017", false)),
            ),
            pre.headerRows,
        )
        assertEquals("BỘ LUẬT HÌNH SỰ", pre.typeLine)
        assertEquals("", pre.name)
        assertEquals(emptyList<String>(), pre.body)
    }

    @Test
    fun parseGeminiResponse_layTextTuJson() {
        // JSON Gemini trả về: candidates[0].content.parts[].text (có thể nhiều part).
        val json = """
            {"candidates": [{"content": {"parts": [
                {"text": "Điều 1. Phạm vi điều chỉnh\n"},
                {"text": "Nội dung điều 1."}
            ], "role": "model"}, "finishReason": "STOP"}]}
        """.trimIndent()
        val res = GeminiClient.parseGeminiResponse(json)
        assertTrue(res.isSuccess)
        assertEquals("Điều 1. Phạm vi điều chỉnh\nNội dung điều 1.", res.getOrNull())
    }

    @Test
    fun parseGeminiResponse_khongCoCandidatesThiLoi() {
        assertTrue(GeminiClient.parseGeminiResponse("""{"candidates": []}""").isFailure)
        assertTrue(GeminiClient.parseGeminiResponse("""{"error": {"code": 400}}""").isFailure)
        assertTrue(GeminiClient.parseGeminiResponse("khong phai json").isFailure)
    }

    @Test
    fun cleaned_renamesOldPreambleTitle() {
        // Nút mở đầu import trước bản sửa tên "Lời mở đầu" — hiển thị lại
        // thành "Mở đầu" mà không cần import lại (góp ý user 02/12/2026).
        val cached = LawNode(level = 0, number = "", title = "Lời mở đầu", lineNo = 0)
        assertEquals("Mở đầu", cached.cleaned().title)
        assertEquals("Mở đầu", cached.cleaned().displayTitle)
    }
}
