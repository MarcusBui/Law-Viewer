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
        assertTrue(bodies[2].contains("Bộ luật Hình sự có nhiệm vụ"))
        assertTrue(bodies[3].contains("Điều 2. Cơ sở của trách nhiệm hình sự"))
    }
}
