package com.elf.assistant.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.elf.assistant.core.model.PriorityLevel
import com.elf.assistant.core.model.ThemeChoice

@Immutable
data class Tones(
    val bg: Color, val card: Color, val hero: Color, val line: Color, val text: Color, val soft: Color,
    val blue: Color, val violet: Color, val red: Color, val orange: Color, val green: Color, val dark: Boolean,
) {
    fun level(l: PriorityLevel) = when (l) { PriorityLevel.P0 -> red; PriorityLevel.P1 -> orange; PriorityLevel.P2 -> blue; PriorityLevel.P3 -> violet; else -> soft }
}

private val Oled = Tones(Color(0xFF000000), Color(0xFF10131B), Color(0xFF151B33), Color(0xFF232938), Color(0xFFF3F5FB), Color(0xFF9DA7BC), Color(0xFF6E95FF), Color(0xFFA88BFF), Color(0xFFFF7A80), Color(0xFFFFB65C), Color(0xFF55D6A2), true)
private val Day = Tones(Color(0xFFF4F6FB), Color(0xFFFFFFFF), Color(0xFFE9EEFF), Color(0xFFDDE2EE), Color(0xFF10131B), Color(0xFF596275), Color(0xFF2F5BEA), Color(0xFF6B45E0), Color(0xFFC93545), Color(0xFFB25E00), Color(0xFF13805A), false)

val LocalTones = staticCompositionLocalOf { Oled }
val tones @Composable get() = LocalTones.current

@Composable
fun ElfTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val dark = when (choice) { ThemeChoice.DARK -> true; ThemeChoice.LIGHT -> false; ThemeChoice.SYSTEM -> isSystemInDarkTheme() }
    val t = if (dark) Oled else Day
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = t.blue, onPrimary = if (dark) Color(0xFF07102B) else Color.White, secondary = t.violet, background = t.bg, onBackground = t.text, surface = t.bg, onSurface = t.text,
        surfaceVariant = t.card, onSurfaceVariant = t.soft, outline = t.soft, outlineVariant = t.line, error = t.red, surfaceContainer = t.card, surfaceContainerHigh = t.card, surfaceContainerHighest = t.line,
        secondaryContainer = t.hero, onSecondaryContainer = t.text, primaryContainer = t.hero, onPrimaryContainer = t.text,
    )
    val base = Typography()
    MaterialTheme(
        scheme,
        typography = base.copy(
            headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em, fontSize = 27.sp, lineHeight = 33.sp),
            titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em, fontSize = 21.sp, lineHeight = 27.sp),
            titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 21.sp, letterSpacing = 0.sp),
            bodyMedium = base.bodyMedium.copy(lineHeight = 20.sp, letterSpacing = 0.sp),
        ),
    ) { CompositionLocalProvider(LocalTones provides t, LocalContentColor provides t.text, content = content) }
}

@Composable
fun Ico(@DrawableRes id: Int, label: String? = null, tint: Color = tones.soft, size: Dp = 22.dp) = Icon(painterResource(id), label, Modifier.size(size), tint)

@Composable
fun Txt(s: String, style: TextStyle = MaterialTheme.typography.bodyMedium, color: Color = tones.text, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) =
    Text(s, modifier, color, style = style, maxLines = lines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)

@Composable
fun Card(modifier: Modifier = Modifier, hero: Boolean = false, onClick: (() -> Unit)? = null, pad: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    val t = tones
    val shape = RoundedCornerShape(24.dp)
    val fill = if (hero) Brush.linearGradient(listOf(t.hero, if (t.dark) Color(0xFF221A3D) else Color(0xFFF0EAFF))) else Brush.linearGradient(listOf(t.card, t.card))
    Column(modifier.fillMaxWidth().clip(shape).background(fill).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(pad), content = content)
}

@Composable
fun SectionTitle(s: String, action: String? = null, onAction: () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Txt(s, MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    if (action != null) TextButton(onAction) { Text(action) }
}

@Composable
fun Tag(s: String, color: Color) = Box(Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = if (tones.dark) .16f else .12f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
    Txt(s, MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color)
}
