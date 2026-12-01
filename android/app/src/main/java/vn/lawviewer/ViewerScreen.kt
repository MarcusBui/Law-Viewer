package vn.lawviewer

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
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Màn hình xem luật, giống ảnh mẫu user gửi:
 * - Trái: cây đề mục Phần / Chương / Mục / Điều (bấm → nhảy tới Điều).
 * - Phải: nội dung theo Điều.
 * - Tablet / màn rộng (>= 840dp): 2 cột thật. Điện thoại: đề mục ở trên (thu gọn
 *   được), nội dung ở dưới — cùng 1 code, không làm 2 màn hình riêng.
 * - Tìm trong luật: ô tìm không dấu (foldVi) lọc cây đề mục; bấm kết quả thì
 *   nhảy tới Điều đó.
 * - "Nhờ Muse đọc hộ" + "Nhập kết quả từ Muse": chỉ hiện khi Điều đang xem
 *   trích text được ít ký tự (file scan khó) — xem LawViewModel.sectionNeedsMuseHelp.
 *
 * Phase 1 UX/UI (skill ui-ux-pro-max): chữ qua MaterialTheme.typography, màu qua
 * colorScheme (sáng/tối theo hệ thống), thân văn bản serif 16sp/26sp, nội dung
 * giới hạn 680dp căn giữa (65–75 ký tự/dòng), hàng đề mục tối thiểu 48dp.
 */
@Composable
fun ViewerScreen(vm: LawViewModel) {
    val context = LocalContext.current
    val doc by vm.currentDoc.collectAsState()
    val nodes by vm.nodes.collectAsState()
    val sections by vm.sections.collectAsState()
    val selected by vm.selectedNodeIndex.collectAsState()
    val viewerQuery by vm.viewerQuery.collectAsState()
    val showPrivacy by vm.showPrivacyDialog.collectAsState()
    val pendingPage by vm.pendingMusePage.collectAsState()
    val museBusy by vm.museHelpBusy.collectAsState()
    val showPaste by vm.showPasteDialog.collectAsState()

    val contentState = rememberLazyListState()
    // Nhảy tới Điều khi bấm cây đề mục.
    LaunchedEffect(selected) {
        selected?.let { contentState.scrollToItem(it.coerceIn(0, (sections.size - 1).coerceAtLeast(0))) }
    }

    val d = doc ?: return
    val filteredNodes = remember(nodes, viewerQuery) {
        if (viewerQuery.isBlank()) nodes
        else {
            val kw = foldVi(viewerQuery.trim())
            nodes.filter { foldVi(it.displayTitle).contains(kw) }
        }
    }
    // Điều đang chọn (mặc định Điều đầu tiên) — dùng cho nút Muse đọc hộ.
    val currentSection = selected ?: 0
    val needsHelp = vm.sectionNeedsMuseHelp(currentSection)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Text(prettyTitle(d), style = MaterialTheme.typography.titleLarge)
            // Chỉ hiện dòng số/ngày/cơ quan khi có dữ liệu thật — formatDate("")
            // trả "---" nên trước đây luật chưa parse được metadata hiện "---" trơ trọi.
            val subtitle = listOf(
                d.code,
                d.date.let { if (it.isEmpty()) "" else formatDate(it) },
                d.issuer,
            ).filter { it.isNotEmpty() && it != "---" }.joinToString(" • ")
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = viewerQuery,
                onValueChange = { vm.setViewerQuery(it) },
                label = { Text("Tìm trong luật (gõ không dấu cũng được)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            // Hàng nút Muse: chỉ hiện khi Điều đang xem khó đọc (scan).
            if (needsHelp) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { vm.onMuseHelpClicked(context, currentSection) },
                        enabled = !museBusy,
                    ) { Text(if (museBusy) "Đang chụp trang..." else "Nhờ Muse đọc hộ") }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = { vm.openPasteImport(currentSection) }) {
                        Text("Nhập kết quả từ Muse")
                    }
                }
                Text(
                    "Trang/Điều này trích text được ít chữ (file scan). Nhờ Muse đọc hộ " +
                        "chỉ gửi đúng 1 trang đang xem, không gửi cả file.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (wide) {
                Row(modifier = Modifier.weight(1f)) {
                    OutlineList(
                        nodes = filteredNodes,
                        allNodes = nodes,
                        selected = selected,
                        onSelect = { vm.selectNode(nodes.indexOf(it)) },
                        modifier = Modifier.width(320.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    // Nội dung giới hạn 680dp căn giữa (65–75 ký tự/dòng).
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                        ContentList(
                            sections = sections,
                            state = contentState,
                            modifier = Modifier.widthIn(max = 680.dp).fillMaxHeight(),
                        )
                    }
                }
            } else {
                var outlineExpanded by remember { mutableStateOf(true) }
                TextButton(onClick = { outlineExpanded = !outlineExpanded }) {
                    Text(if (outlineExpanded) "Ẩn đề mục ▲" else "Hiện đề mục ▼ (${nodes.size} mục)")
                }
                if (outlineExpanded) {
                    OutlineList(
                        nodes = filteredNodes,
                        allNodes = nodes,
                        selected = selected,
                        onSelect = { vm.selectNode(nodes.indexOf(it)) },
                        modifier = Modifier.fillMaxWidth().height(220.dp),
                    )
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    ContentList(
                        sections = sections,
                        state = contentState,
                        modifier = Modifier.widthIn(max = 680.dp).fillMaxHeight(),
                    )
                }
            }
            Row {
                TextButton(onClick = { vm.backHome() }) { Text("← Về danh sách") }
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
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state = state,
        modifier = modifier.background(MaterialTheme.colorScheme.surface).padding(16.dp),
    ) {
        itemsIndexed(sections) { index, section ->
            if (index > 0) {
                Divider(color = MaterialTheme.colorScheme.outline, thickness = 1.dp)
                Spacer(modifier = Modifier.height(16.dp))
            }
            // Tiêu đề in đậm 1 lần duy nhất: thân Điều đã bỏ dòng tiêu đề
            // (OutlineParser.sectionBodies) nên không còn lặp 2 lần nữa.
            Text(section.node.displayTitle, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            // Thân văn bản: serif 16sp/26sp — đọc dài đỡ mỏi, giống văn bản giấy.
            Text(
                section.body,
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Serif,
                textAlign = TextAlign.Justify,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
        if (sections.isEmpty()) {
            item {
                Text(
                    "Luật này chưa có nội dung trích được (file scan).",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
