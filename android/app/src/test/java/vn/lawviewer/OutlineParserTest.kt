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
    fun blhsSample_parses1Phan1Chuong3Dieu() {
        val nodes = OutlineParser.parseOutline(blhsSample)
        assertEquals(5, nodes.size)
        assertEquals(1, nodes.count { it.level == 1 })
        assertEquals(1, nodes.count { it.level == 2 })
        assertEquals(3, nodes.count { it.level == 4 })

        val phan = nodes[0]
        assertEquals(1, phan.level)
        assertEquals("1", phan.number)
        assertEquals("NHỮNG QUY ĐỊNH CHUNG", phan.title)

        val chuong = nodes[1]
        assertEquals(2, chuong.level)
        assertEquals("I", chuong.number)
        assertEquals("ĐIỀU KHOẢN CƠ BẢN", chuong.title)

        assertEquals("1", nodes[2].number)
        assertEquals("Nhiệm vụ của Bộ luật Hình sự", nodes[2].title)
        assertEquals("2", nodes[3].number)
        assertEquals("Cơ sở của trách nhiệm hình sự", nodes[3].title)
        assertEquals("3", nodes[4].number)
        assertEquals("Nguyên tắc xử lý", nodes[4].title)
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
        assertEquals(1, nodes.size)
        assertEquals("1", nodes[0].number)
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
        // Thân Phần/Chương chỉ có dòng tiêu đề → bỏ hết (Phần "thứ nhất" khớp
        // nút số 1 dù displayTitle ghi "Phần thứ 1. ...").
        assertTrue(bodies[0].isEmpty())
        assertTrue(bodies[1].isEmpty())
        assertTrue(bodies[2].contains("Bộ luật Hình sự có nhiệm vụ"))
        // Thân Điều 2 KHÔNG còn dòng tiêu đề: viewer đã hiển thị displayTitle
        // làm tiêu đề in đậm, giữ lại sẽ lặp 2 lần (xấu, như NQ 04.2025).
        assertTrue(!bodies[3].contains("Điều 2."))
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
    fun repairDotBelow_nq04Cases() {
        // Dấu chấm dưới bị trích thành "•" rời + khoảng trắng giả (file thật NQ 04.2025).
        assertEquals("Hiệu lực thi hành", repairDotBelow("Hiê• u lư• c thi hành"))
        assertEquals("Bộ luật Hình sự", repairDotBelow("Bô•  luâ• t Hình sư•"))
        assertEquals("khoản 1 Điều 51 của Bộ luật Hình sự", repairDotBelow("khoản 1 Điều 51 của Bô•  luâ• t Hình sư•"))
        // "•" không đi sau nguyên âm thì giữ nguyên (bullet đầu dòng, phân cách).
        assertEquals("• Nội dung\n• Mục khác", repairDotBelow("• Nội dung\n• Mục khác"))
        assertEquals("a • b", repairDotBelow("a • b"))
    }
}
