package vn.lawviewer

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Tái dùng bảng màu TuVanBan-Android (xanh lá đậm) — đổi tên theme cho Law Viewer.
val Brand = Color(0xFF1F5136)
val BrandDark = Color(0xFF163B27)
val BrandSoft = Color(0xFFE3F2EA)
val Amber = Color(0xFFD98E04)
val AmberSoft = Color(0xFFFEF3C7)
val Blue = Color(0xFF2563EB)
val BlueSoft = Color(0xFFDBEAFE)
val Danger = Color(0xFFB42318)
val DangerSoft = Color(0xFFFEE4E2)
val Muted = Color(0xFF64748B)
val Ink = Color(0xFF0F172A)
val PageBg = Color(0xFFF3F6F4)
val CardBorder = Color(0xFFE2E8F0)
val ChipBg = Color(0xFFF1F5F9)

private val LawShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
)

@Composable
fun LawViewerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Brand,
            onPrimary = Color.White,
            primaryContainer = BrandSoft,
            onPrimaryContainer = Brand,
            secondaryContainer = BrandSoft,
            onSecondaryContainer = Brand,
            background = PageBg,
            surface = Color.White,
            surfaceVariant = ChipBg,
            outline = CardBorder,
            outlineVariant = CardBorder,
            error = Danger,
        ),
        shapes = LawShapes,
        content = content,
    )
}
