package vn.lawviewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Màn hình xem luật — Phase 3 UX/UI (skill ui-ux-pro-max):
 * - TopAppBar thật: nút back "←" về danh sách + tiêu đề luật + actions
 *   (cỡ chữ A, chế độ đọc ☾, mở đề mục ☰ trên điện thoại).
 * - Tablet (>= 840dp): đề mục là panel trái 320dp. Điện thoại: đề mục thành
 *   NavigationDrawer (vuốt/bấm ☰), ô tìm trong đề mục nằm ngay trên panel.
 * - Chế độ đọc (Sáng/Sepia/Tối) + cỡ chữ (15/16/18) chỉ đổi vùng nội dung,
 *   lưu theo máy (SharedPreferences). Nội dung tối đa 680dp căn giữa.
 * - Thanh tiến độ đọc dưới app bar + nút "↑" về đầu trang khi cuộn xa.
 * - "Nhờ Muse đọc hộ" gom vào card cảnh báo (chỉ hiện khi Điều đang xem khó đọc).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(vm: LawViewModel) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.loadReadingPrefs(context) }

    val showPrivacy by vm.showPrivacyDialog.collectAsState()
    val pendingPage by vm.pendingMusePage.collectAsState()
    val showPaste by vm.showPasteDialog.collectAsState()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val closeDrawer: () -> Unit = { scope.launch { drawerState.close() } }
        val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }
        if (wide) {
            ViewerScaffold(vm, wide = true, onOpenDrawer = openDrawer)
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet {
                        OutlinePanel(vm, modifier = Modifier.fillMaxSize(), onAfterSelect = closeDrawer)
                    }
                },
            ) {
                ViewerScaffold(vm, wide = false, onOpenDrawer = openDrawer)
            }
        }
    }

    // ---- Cảnh báo riêng tư (hiện 1 lần, user xác nhận mới share) ----
    if (showPrivacy) {
        AlertDialog(
            onDismissRequest = { vm.dismissPrivacyDialog() },
            title = { Text("Gửi trang này cho Muse đọc hộ?") },
            text = {
                Text(
                    "Chỉ gửi đúng trang ${pendingPage ?: "?"} đang xem (ảnh PNG), " +
                        "không gửi cả file luật.\n\n" +
                        "Ảnh sẽ đi qua app chat mà bạn chọn (cần mạng). " +
                        "Đừng dùng tính năng này cho trang có thông tin nhạy cảm.",
                )
            },
            confirmButton = {
                Button(onClick = { vm.confirmPrivacyAndShare(context) }) {
                    Text("Tôi hiểu, chia sẻ trang này")
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissPrivacyDialog() }) { Text("Hủy") }
            },
        )
    }

    // ---- Nhập kết quả từ Muse: paste → preview cây → Lưu mới ghi ----
    if (showPaste) {
        PasteResultDialog(vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerScaffold(vm: LawViewModel, wide: Boolean, onOpenDrawer: () -> Unit) {
    val doc by vm.currentDoc.collectAsState()
    val sections by vm.sections.collectAsState()
    val selected by vm.selectedNodeIndex.collectAsState()
    val museBusy by vm.museHelpBusy.collectAsState()
    val fontSize by vm.readingFontSize.collectAsState()
    val readingTheme by vm.readingTheme.collectAsState()

    val contentState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var fontMenuOpen by remember { mutableStateOf(false) }
    var themeMenuOpen by remember { mutableStateOf(false) }

    // Nhảy tới Điều khi bấm cây đề mục.
    LaunchedEffect(selected) {
        selected?.let { contentState.scrollToItem(it.coerceIn(0, (sections.size - 1).coerceAtLeast(0))) }
    }

    val d = doc ?: return
    val currentSection = selected ?: 0
    val needsHelp = vm.sectionNeedsMuseHelp(currentSection)
    val colors = readingColors(readingTheme)
    val progress = if (sections.size > 1) {
        contentState.firstVisibleItemIndex.toFloat() / (sections.size - 1)
    } else {
        0f
    }
    val showTopButton = contentState.firstVisibleItemIndex > 2
    val subtitle = listOf(
        d.code,
        d.date.let { if (it.isEmpty()) "" else formatDate(it) },
        d.issuer,
    ).filter { it.isNotEmpty() && it != "---" }.joinToString(" • ")

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                prettyTitle(d),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitle.isNotEmpty()) {
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        TextButton(onClick = { vm.backHome() }) {
                            Text("←", style = MaterialTheme.typography.titleLarge)
                        }
                    },
                    actions = {
                        if (!wide) {
                            TextButton(onClick = onOpenDrawer) {
                                Text("☰", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        TextButton(onClick = { fontMenuOpen = true }) {
                            Text("A", style = MaterialTheme.typography.titleMedium)
                        }
                        DropdownMenu(
                            expanded = fontMenuOpen,
                            onDismissRequest = { fontMenuOpen = false },
                        ) {
                            listOf(15 to "Nhỏ", 16 to "Vừa", 18 to "Lớn").forEach { (size, label) ->
                                DropdownMenuItem(
                                    text = { Text("$label ($size)") },
                                    onClick = { vm.setReadingFontSize(size); fontMenuOpen = false },
                                    trailingIcon = { if (fontSize == size) Text("✓") },
                                )
                            }
                        }
                        TextButton(onClick = { themeMenuOpen = true }) {
                            Text("☾", style = MaterialTheme.typography.titleLarge)
                        }
                        DropdownMenu(
                            expanded = themeMenuOpen,
                            onDismissRequest = { themeMenuOpen = false },
                        ) {
                            listOf(
                                ReadingTheme.Light to "Sáng",
                                ReadingTheme.Sepia to "Sepia",
                                ReadingTheme.Dark to "Tối",
                            ).forEach { (theme, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = { vm.setReadingTheme(theme); themeMenuOpen = false },
                                    trailingIcon = { if (readingTheme == theme) Text("✓") },
                                )
                            }
                        }
                    },
                )
                if (sections.isNotEmpty()) {
                    LinearProgressIndicator(
                        progress = progress,
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
        },
        floatingActionButton = {
            if (showTopButton) {
                SmallFloatingActionButton(
                    onClick = { scope.launch { contentState.scrollToItem(0) } },
                ) { Text("↑", style = MaterialTheme.typography.titleLarge) }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (needsHelp) {
                MuseHelpCard(vm, currentSection, museBusy)
            }
            if (wide) {
                Row(modifier = Modifier.weight(1f)) {
                    OutlinePanel(vm, modifier = Modifier.width(320.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    // Nội dung giới hạn 680dp căn giữa (65–75 ký tự/dòng).
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                        ContentList(
                            sections = sections,
                            state = contentState,
                            fontSize = fontSize,
                            colors = colors,
                            modifier = Modifier.widthIn(max = 680.dp).fillMaxHeight(),
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    ContentList(
                        sections = sections,
                        state = contentState,
                        fontSize = fontSize,
                        colors = colors,
                        modifier = Modifier.widthIn(max = 680.dp).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

/** Màu vùng nội dung theo chế độ đọc — chỉ đổi vùng đọc, không đổi theme app. */
private data class ReadingColors(val bg: Color, val text: Color, val muted: Color, val divider: Color)

private fun readingColors(theme: ReadingTheme): ReadingColors = when (theme) {
    ReadingTheme.Light -> ReadingColors(
        bg = Color.White,
        text = Color(0xFF0F172A),
        muted = Color(0xFF475569),
        divider = Color(0xFFE2E8F0),
    )
    ReadingTheme.Sepia -> ReadingColors(
        bg = Color(0xFFFDF6E3),
        text = Color(0xFF433422),
        muted = Color(0xFF7A6A4F),
        divider = Color(0xFFE5D9B8),
    )
    ReadingTheme.Dark -> ReadingColors(
        bg = Color(0xFF1B211D),
        text = Color(0xFFE8EDE9),
        muted = Color(0xFF9AA79E),
        divider = Color(0xFF2C3831),
    )
}

/** Panel đề mục: ô tìm không dấu + cây Phần/Chương/Mục/Điều (dùng chung cho
 * panel tablet và drawer điện thoại). */
@Composable
private fun OutlinePanel(
    vm: LawViewModel,
    modifier: Modifier = Modifier,
    onAfterSelect: () -> Unit = {},
) {
    val viewerQuery by vm.viewerQuery.collectAsState()
    val nodes by vm.nodes.collectAsState()
    val selected by vm.selectedNodeIndex.collectAsState()
    val filteredNodes = remember(nodes, viewerQuery) {
        if (viewerQuery.isBlank()) nodes
        else {
            val kw = foldVi(viewerQuery.trim())
            nodes.filter { foldVi(it.displayTitle).contains(kw) }
        }
    }
    Column(modifier = modifier.background(MaterialTheme.colorScheme.surface)) {
        OutlinedTextField(
            value = viewerQuery,
            onValueChange = { vm.setViewerQuery(it) },
            label = { Text("Tìm trong đề mục") },
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            singleLine = true,
        )
        OutlineList(
            nodes = filteredNodes,
            allNodes = nodes,
            selected = selected,
            onSelect = { node ->
                vm.selectNode(nodes.indexOf(node))
                onAfterSelect()
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun OutlineList(
    nodes: List<LawNode>,
    allNodes: List<LawNode>,
    selected: Int?,
    onSelect: (LawNode) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier.background(MaterialTheme.colorScheme.surface)) {
        itemsIndexed(nodes) { _, node ->
            val index = allNodes.indexOf(node)
            val indent = when (node.level) {
                0 -> 0.dp
                1 -> 0.dp
                2 -> 12.dp
                3 -> 24.dp
                else -> 36.dp
            }
            Text(
                text = node.displayTitle,
                style = if (node.level <= 2) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                fontWeight = if (node.level <= 2) FontWeight.Bold else FontWeight.Normal,
                color = if (index == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onSelect(node) }
                    .background(if (index == selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .padding(start = indent, top = 6.dp, bottom = 6.dp, end = 8.dp),
            )
        }
    }
}

@Composable
private fun ContentList(
    sections: List<LawSection>,
    state: androidx.compose.foundation.lazy.LazyListState,
    fontSize: Int,
    colors: ReadingColors,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state = state,
        modifier = modifier.background(colors.bg).padding(16.dp),
    ) {
        itemsIndexed(sections) { index, section ->
            if (index > 0) {
                Divider(color = colors.divider, thickness = 1.dp)
                Spacer(modifier = Modifier.height(16.dp))
            }
            // Tiêu đề in đậm 1 lần duy nhất: thân Điều đã bỏ dòng tiêu đề
            // (OutlineParser.sectionBodies) nên không còn lặp 2 lần nữa.
            // Phần mở đầu (level 0) KHÔNG hiện tiêu đề "Mở đầu" trong nội
            // dung — trong cây đề mục ghi "Mở đầu" là đủ, thân bắt đầu luôn
            // bằng quốc hiệu, tiêu ngữ (góp ý user 02/12/2026).
            if (section.node.level != 0) {
                Text(
                    section.node.displayTitle,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = (fontSize + 2).sp,
                        lineHeight = ((fontSize + 2) * 1.33f).sp,
                        color = colors.text,
                    ),
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
            // Thân văn bản: serif, cỡ chữ theo chế độ đọc (15/16/18).
            // Các dòng PDF đã nối thành đoạn (reflow) rồi mới căn đều — nếu
            // không nối, mỗi dòng PDF là 1 đoạn riêng thì Justify không kéo
            // giãn được gì, mép phải vẫn lởm chởm dòng ngắn dòng dài.
            // Khoản/Điểm thụt đầu dòng treo như bản gốc: dòng nối tiếp thẳng
            // hàng với chữ sau "1."/"a)", không tụt về lề trái.
            val annotatedBody = remember(section.body, section.node.level) {
                buildBodyAnnotated(section.body, section.node.level == 0)
            }
            Text(
                annotatedBody,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = fontSize.sp,
                    lineHeight = (fontSize * 1.625f).sp,
                    fontFamily = FontFamily.Serif,
                    color = colors.text,
                ),
                textAlign = TextAlign.Justify,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
        if (sections.isEmpty()) {
            item {
                Text(
                    "Luật này chưa có nội dung trích được (file scan).",
                    color = colors.muted,
                )
            }
        }
    }
}

/**
 * Thân Điều thành AnnotatedString — mỗi đoạn 1 ParagraphStyle:
 * - Thân: căn đều 2 bên (Justify) + thụt đầu dòng treo cho Khoản ("1. ...":
 *   dòng đầu ở lề, dòng nối thụt 24sp) và Điểm ("a) ...": dòng đầu thụt
 *   24sp, dòng nối thụt 48sp).
 * - Khối mở đầu: quốc hiệu, tiêu ngữ, loại + tên văn bản thì căn giữa và
 *   in đậm như bản gốc; phần "Căn cứ..." thì căn đều như thân Điều.
 * - Các dòng PDF đã nối thành đoạn trước (TextClean.formatSectionBody) nên
 *   Justify mới kéo giãn đúng các dòng chưa hết câu; dòng hết câu (".")
 *   là dòng cuối đoạn nên được xuống dòng ngắn như thường.
 */
private fun buildBodyAnnotated(body: String, isPreamble: Boolean): AnnotatedString {
    return buildAnnotatedString {
        val paragraphs = formatSectionBody(body, isPreamble)
        paragraphs.forEachIndexed { idx, para ->
            val indent = when {
                para.center -> null
                isKhoanStart(para.text) ->
                    TextIndent(firstLine = 0.sp, restLine = 24.sp)
                isDiemStart(para.text) ->
                    TextIndent(firstLine = 24.sp, restLine = 48.sp)
                else -> null
            }
            val align = if (para.center) TextAlign.Center else TextAlign.Justify
            withStyle(ParagraphStyle(textAlign = align, textIndent = indent)) {
                if (para.bold) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(para.text) }
                } else {
                    append(para.text)
                }
            }
            if (idx < paragraphs.lastIndex) append("\n")
        }
    }
}

/** Card "Nhờ Muse đọc hộ" — chỉ hiện khi Điều đang xem khó đọc (file scan). */
@Composable
private fun MuseHelpCard(vm: LawViewModel, section: Int, museBusy: Boolean) {
    val context = LocalContext.current
    val doc by vm.currentDoc.collectAsState()
    val ocrInstalling by vm.ocrInstalling.collectAsState()
    val needsOcr = doc?.needsOcr == true
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                if (needsOcr) "Luật này cần OCR (text trích được ít chữ hoặc bị lỗi)."
                else "Trang này trích text được ít chữ (file scan).",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "Nhờ Muse đọc hộ chỉ gửi đúng 1 trang đang xem, không gửi cả file.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(modifier = Modifier.height(8.dp))
            // Luật chưa OCR xong (user bấm "Để sau" lúc import, hoặc text layer
            // rác): cho OCR lại ngay tại đây thay vì phải xóa rồi import lại.
            if (needsOcr) {
                Row {
                    Button(
                        onClick = { vm.ocrCurrentDoc(context) },
                        enabled = !ocrInstalling && !museBusy,
                    ) { Text(if (ocrInstalling) "Đang OCR..." else "OCR lại bằng Tesseract") }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
            Row {
                Button(
                    onClick = { vm.onMuseHelpClicked(context, section) },
                    enabled = !museBusy,
                ) { Text(if (museBusy) "Đang chụp trang..." else "Nhờ Muse đọc hộ") }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(onClick = { vm.openPasteImport(section) }) {
                    Text("Nhập kết quả từ Muse")
                }
            }
        }
    }
}

/** Tiêu đề hiển thị: tên luật nếu có, không thì tên file bỏ đuôi + gạch dưới. */
private fun prettyTitle(doc: LawDoc): String {
    if (doc.title.isNotBlank()) return doc.title
    val name = doc.fileName?.trim().orEmpty()
    if (name.isEmpty()) return "Luật"
    return name.substringBeforeLast('.').replace('_', ' ')
        .replace(Regex("\\s+"), " ").trim().ifEmpty { "Luật" }
}

/** Hộp paste kết quả Muse: paste → preview cây Điều → bấm Lưu mới ghi vào Room. */
@Composable
private fun PasteResultDialog(vm: LawViewModel) {
    val pasted by vm.pastedText.collectAsState()
    val preview by vm.pastedPreview.collectAsState()
    AlertDialog(
        onDismissRequest = { vm.dismissPasteDialog() },
        title = { Text("Nhập kết quả từ Muse") },
        text = {
            Column {
                Text(
                    "Paste text Muse trả về vào ô dưới. App parse lại cây đề mục " +
                        "để bạn xem trước — chỉ khi bạn bấm Lưu thì mới ghi vào máy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = pasted,
                    onValueChange = { vm.updatePastedText(it) },
                    label = { Text("Paste text ở đây") },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (pasted.isNotBlank() && preview.isEmpty()) {
                    Text(
                        "Không parse được đề mục nào từ text này — kiểm tra lại định dạng Điều.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (preview.isNotEmpty()) {
                    Text(
                        "Preview: ${preview.size} mục",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    LazyColumn(modifier = Modifier.height(160.dp)) {
                        itemsIndexed(preview) { _, n ->
                            Text(n.displayTitle, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { vm.savePasted() },
                enabled = pasted.isNotBlank() && preview.isNotEmpty(),
            ) { Text("Lưu") }
        },
        dismissButton = {
            TextButton(onClick = { vm.dismissPasteDialog() }) { Text("Hủy (không ghi gì)") }
        },
    )
}
