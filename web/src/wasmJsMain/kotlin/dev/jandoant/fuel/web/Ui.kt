package dev.jandoant.fuel.web

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jandoant.fuel.core.model.MacroNumbers
import dev.jandoant.fuel.web.res.Res
import dev.jandoant.fuel.web.res.manrope
import org.jetbrains.compose.resources.Font

/** Tokens from docs/design-system.md (style D, V2Mix). */
object C {
    val Bg = Color(0xFFF6F3EE)
    val Surface = Color(0xFFFFFFFF)
    val Ink = Color(0xFF1E1B18)
    val Muted = Color(0xFF776E65)
    val Subtle = Color(0xFF857C73)
    val Line = Color(0xFFEFE9E1)
    val Dashed = Color(0xFFDDD5CB)
    val InputBorder = Color(0xFFDED6CB)
    val Accent = Color(0xFF22A06B)
    val AccentSoft = Color(0xFFBFE6D2)
    val AccentText = Color(0xFF177A50)
    val AccentBg = Color(0xFFE6F5EC)
    val Protein = Color(0xFF4F46E5)
    val Fat = Color(0xFFEA6A2A)
    val Carbs = Color(0xFF1F9D63)
    val Fiber = Color(0xFFA27B2C)
    val Recipe = Color(0xFF7048C7)
    val RecipeBg = Color(0xFFF1EBFC)
    val Warning = Color(0xFFC2410C)
    val WarningBg = Color(0xFFFFEDE3)
    val Outline = Color(0xFFD6CEC4)
}

val LocalFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

@Composable
fun FuelTheme(content: @Composable () -> Unit) {
    val family = FontFamily(
        Font(Res.font.manrope, FontWeight.Medium),
        Font(Res.font.manrope, FontWeight.SemiBold),
        Font(Res.font.manrope, FontWeight.Bold),
        Font(Res.font.manrope, FontWeight.ExtraBold),
    )
    CompositionLocalProvider(LocalFont provides family, content = content)
}

@Composable
fun style(size: Int = 15, weight: FontWeight = FontWeight.Medium, color: Color = C.Ink) =
    TextStyle(fontFamily = LocalFont.current, fontSize = size.sp, fontWeight = weight, color = color, lineHeight = (size * 1.35).sp)

@Composable
fun T(text: String, modifier: Modifier = Modifier, size: Int = 15, weight: FontWeight = FontWeight.Medium, color: Color = C.Ink, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style(size, weight, color), maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Card(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable () -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Surface).padding(padding)) { content() }

@Composable
fun Button(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true) {
    val bg = when { !enabled -> C.Line; primary -> C.Accent; else -> C.Surface }
    val fg = when { !enabled -> C.Subtle; primary -> Color.White; else -> C.Ink }
    Box(
        modifier.clip(RoundedCornerShape(999.dp)).background(bg)
            .then(if (primary && enabled) Modifier else Modifier.border(1.5.dp, C.InputBorder, RoundedCornerShape(999.dp)))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) { T(text, size = 14, weight = FontWeight.Bold, color = fg) }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp)).background(if (selected) C.Ink else C.Surface)
            .border(1.5.dp, if (selected) C.Ink else C.InputBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    ) { T(text, size = 13, weight = FontWeight.SemiBold, color = if (selected) Color.White else C.Ink) }
}

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    number: Boolean = false,
) {
    Column(modifier) {
        if (label.isNotEmpty()) T(label, size = 12, weight = FontWeight.SemiBold, color = C.Muted, modifier = Modifier.padding(bottom = 4.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = style(15, FontWeight.SemiBold),
            cursorBrush = SolidColor(C.Accent),
            keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Surface)
                        .border(1.5.dp, C.InputBorder, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) T(placeholder, color = C.Subtle, maxLines = 1)
                    inner()
                }
            },
        )
    }
}

/** Eaten checkbox: accent circle with a check when eaten, outline when planned (design system). */
@Composable
fun EatenBox(eaten: Boolean, onToggle: () -> Unit) {
    Box(
        Modifier.size(26.dp).clip(CircleShape).background(if (eaten) C.Accent else C.Surface)
            .then(if (eaten) Modifier else Modifier.border(2.dp, C.Outline, CircleShape))
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) { if (eaten) T("✓", size = 14, weight = FontWeight.ExtraBold, color = Color.White) }
}

/** kcal · P · F · C · Fib in the fixed order and colours. */
@Composable
fun Macros(n: MacroNumbers, modifier: Modifier = Modifier, size: Int = 12) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        T("P ${n.protein}", size = size, weight = FontWeight.Bold, color = C.Protein)
        T("F ${n.fat}", size = size, weight = FontWeight.Bold, color = C.Fat)
        T("C ${n.carbs}", size = size, weight = FontWeight.Bold, color = C.Carbs)
        T("Fib ${n.fiber}", size = size, weight = FontWeight.Bold, color = C.Fiber)
    }
}

@Composable
fun Divider() = Box(Modifier.padding(vertical = 2.dp).fillMaxWidth().height(1.dp).background(C.Line))

@Composable
fun DashedRow(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.5.dp, C.Dashed, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
    ) { T(text, size = 14, weight = FontWeight.SemiBold, color = C.Muted) }
}
