package vn.lawviewer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey

/**
 * Màn hình chính — Phase 2 UX/UI (skill ui-ux-pro-max):
 * - TopAppBar: tiêu đề + số luật đã import + menu sắp xếp (Mới nhất / Tên A–Z).
 * - Mỗi luật là 1 Card: tiêu đề (tối đa 2 dòng) + metadata + chip trạng thái
 *   (SCAN — cần OCR / Đã có text). Hàng bấm có ripple của Card.
 * - Nút thêm file là FAB (không chiếm chỗ dọc); đang import thì FAB xoay.
 * - Trạng thái rỗng có nút thêm file; tìm không ra thì báo riêng.
 * - Lazy dùng key theo id luật (item không nhảy khi paging).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: LawViewModel) {
    val query by vm.query.collectAsState()
    val sortByTitle by vm.sortByTitle.collectAsState()
    val lawCount by vm.lawCount.collectAsState()
    val importing by vm.importing.collectAsState()
    val laws = vm.laws.collectAsLazyPagingItems()
    var sortMenuOpen by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        uri?.let { vm.importLaw(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Law Viewer", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "$lawCount văn bản",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { sortMenuOpen = true }) {
                        Text(if (sortByTitle) "Tên A–Z ▾" else "Mới nhất ▾")
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Mới nhất") },
                            onClick = { vm.setSort(false); sortMenuOpen = false },
                            trailingIcon = { if (!sortByTitle) Text("✓") },
                        )
                        DropdownMenuItem(
                            text = { Text("Tên A–Z") },
                            onClick = { vm.setSort(true); sortMenuOpen = false },
                            trailingIcon = { if (sortByTitle) Text("✓") },
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { if (!importing) picker.launch("*/*") }) {
                if (importing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("+", style = MaterialTheme.typography.headlineMedium)
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.setQuery(it) },
                label = { Text("Tìm luật (gõ không dấu cũng được)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (laws.itemCount == 0) {
                // Chưa load xong thì paging trả 0 tạm thời — chỉ hiện trạng thái
                // rỗng khi thật sự không có luật nào (count = 0).
                if (lawCount == 0 && query.isBlank()) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Chưa có văn bản nào", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Thêm file PDF hoặc DOCX để bắt đầu đọc.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = { if (!importing) picker.launch("*/*") },
                            enabled = !importing,
                        ) { Text("Thêm file PDF / DOCX") }
                    }
                } else if (query.isNotBlank()) {
                    Text(
                        "Không tìm thấy luật nào khớp \"$query\".",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        count = laws.itemCount,
                        key = laws.itemKey { it.id },
                    ) { i ->
                        val doc = laws[i] ?: return@items
                        Card(
                            onClick = { vm.openLaw(doc) },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    doc.title.ifEmpty { doc.fileName ?: "Luật" },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    listOf(
                                        doc.code,
                                        formatDate(doc.date),
                                        doc.issuer,
                                    ).filter { it.isNotEmpty() }.joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                if (doc.needsOcr) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Text(
                                            "SCAN — cần bật OCR",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                } else {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Text(
                                            "✓ Đã có text",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
