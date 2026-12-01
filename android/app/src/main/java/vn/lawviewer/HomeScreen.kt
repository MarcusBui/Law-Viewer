package vn.lawviewer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems

/** Danh sách luật đã import (paging 50/trang, tìm không dấu qua SQL LIKE). */
@Composable
fun HomeScreen(vm: LawViewModel) {
    val query by vm.query.collectAsState()
    val sortByTitle by vm.sortByTitle.collectAsState()
    val laws = vm.laws.collectAsLazyPagingItems()
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        uri?.let { vm.importLaw(it) }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Text("Law Viewer", style = MaterialTheme.typography.titleLarge)
        Text(
            "Xem luật PDF / DOCX — cây đề mục Phần / Chương / Điều",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { vm.setQuery(it) },
            label = { Text("Tìm luật (gõ không dấu cũng được)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Row {
            Button(onClick = { picker.launch("*/*") }) { Text("Thêm file PDF / DOCX") }
            TextButton(onClick = { vm.toggleSort() }) {
                Text(if (sortByTitle) "Sắp xếp: Tên A–Z" else "Sắp xếp: Mới nhất")
            }
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(laws.itemCount) { i ->
                val doc = laws[i] ?: return@items
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.openLaw(doc) }
                        .padding(vertical = 10.dp),
                ) {
                    Text(
                        doc.title.ifEmpty { doc.fileName ?: "Luật" },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        listOf(doc.code, formatDate(doc.date), doc.issuer).filter { it.isNotEmpty() }.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (doc.needsOcr) {
                        Text(
                            "File scan — cần bật OCR mới đọc được",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
            if (laws.itemCount == 0) {
                item {
                    Text(
                        "Chưa có luật nào. Bấm \"Thêm file PDF / DOCX\" để thêm.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
