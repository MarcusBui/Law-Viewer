package vn.lawviewer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Bảng màu Law Viewer — giữ xanh lá thương hiệu (đồng bộ Tủ văn bản + icon
// #17803A). Màu dùng qua MaterialTheme.colorScheme (token ngữ nghĩa), KHÔNG
// dùng trực tiếp từng màn hình — skill ui-ux-pro-max: token-driven theming.
// Muted light #475569 (đậm hơn #64748B cũ) để chữ phụ đủ tương phản 4.5:1.

// --- Light ---
private val Brand = Color(0xFF1F5136)
private val BrandDark = Color(0xFF163B27)
private val BrandSoft = Color(0xFFE3F2EA)
private val Amber = Color(0xFFD98E04)
private val AmberSoft = Color(0xFFFEF3C7)
private val Danger = Color(0xFFB42318)
private val DangerSoft = Color(0xFFFEE4E2)

private val LightLawColors = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = BrandSoft,
    onPrimaryContainer = Brand,
    secondaryContainer = BrandSoft,
    onSecondaryContainer = Brand,
    tertiary = Amber,
    onTertiary = Color.White,
    tertiaryContainer = AmberSoft,
    onTertiaryContainer = Color(0xFF92400E),
    background = Color(0xFFF3F6F4),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
    surfaceVariant = Color(0xFFF1F5F9),
    outline = Color(0xFFE2E8F0),
    outlineVariant = Color(0xFFE2E8F0),
    error = Danger,
    errorContainer = DangerSoft,
    onErrorContainer = Danger,
)

// --- Dark: primary sáng lên để đủ tương phản 4.5:1 trên nền tối ---
private val DarkLawColors = darkColorScheme(
    primary = Color(0xFF7BC8A4),
    onPrimary = Color(0xFF062015),
    primaryContainer = BrandDark,
    onPrimaryContainer = Color(0xFFA7D9BB),
    secondaryContainer = BrandDark,
    onSecondaryContainer = Color(0xFFA7D9BB),
    tertiary = Color(0xFFF2B544),
    onTertiary = Color(0xFF2A1D00),
    tertiaryContainer = Color(0xFF5C3D00),
    onTertiaryContainer = Color(0xFFFDEBC8),
    background = Color(0xFF101613),
    surface = Color(0xFF1B211D),
    onSurface = Color(0xFFE8EDE9),
    onSurfaceVariant = Color(0xFF9AA79E),
    surfaceVariant = Color(0xFF232B26),
    outline = Color(0xFF2C3831),
    outlineVariant = Color(0xFF2C3831),
    error = Color(0xFFF97066),
    errorContainer = Color(0xFF5A1A15),
    onErrorContainer = Color(0xFFFEE4E2),
)

private val LawShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
)

// Type scale — dùng MaterialTheme.typography, KHÔNG hardcode sp từng chỗ
// (skill ui-ux-pro-max, stack jetpack-compose). Body 16sp/26sp (1.625) theo
// guideline đọc dài (line-height 1.5–1.75); thân văn bản luật dùng thêm
// FontFamily.Serif ở ContentList (xem ViewerScreen.kt).
private val LawTypography = Typography(
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
fun LawViewerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkLawColors else LightLawColors,
        typography = LawTypography,
        shapes = LawShapes,
        content = content,
    )
}
