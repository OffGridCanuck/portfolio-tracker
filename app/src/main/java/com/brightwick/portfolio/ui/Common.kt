package com.brightwick.portfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brightwick.portfolio.data.Pt
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

object C {
    val bg = Color(0xFF0E1116)
    val surface = Color(0xFF171B22)
    val border = Color(0xFF222832)
    val line = Color(0xFF1F242D)
    val nav = Color(0xFF12161C)
    val text = Color(0xFFE8EAED)
    val textSoft = Color(0xFFC9CED6)
    val muted = Color(0xFF9AA3AF)
    val up = Color(0xFF4ADE80)
    val down = Color(0xFFF87171)
    val accent = Color(0xFF8AB8FF)
    val accentBg = Color(0xFF1F3A5F)
    val accentText = Color(0xFFB5D2FF)
    val warn = Color(0xFFFDBA74)
    val warnBg = Color(0xFF3A2A14)
    fun gain(v: Double?) = if (v == null) muted else if (v >= 0) up else down
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = C.bg, surface = C.surface, primary = C.accent, onPrimary = C.bg,
            onBackground = C.text, onSurface = C.text, surfaceVariant = C.surface, outline = C.border,
            primaryContainer = C.accentBg, onPrimaryContainer = C.accentText,
        ),
        content = content,
    )
}

private val cad = NumberFormat.getCurrencyInstance(Locale.CANADA)
fun money(v: Double, signed: Boolean = false): String {
    val s = cad.format(abs(v))
    return if (signed) (if (v >= 0) "+" else "−") + s else if (v < 0) "−$s" else s
}
fun pct(v: Double?): String = if (v == null) "—" else (if (v >= 0) "+" else "−") + String.format(Locale.CANADA, "%.2f%%", abs(v))
fun price(v: Double?, decimals: Int = 2): String =
    if (v == null) "—" else String.format(Locale.CANADA, "%,.${decimals}f", v)
fun qty(v: Double): String = if (v == Math.floor(v)) String.format(Locale.CANADA, "%,.0f", v) else String.format(Locale.CANADA, "%,.4f", v).trimEnd('0')

val tabular = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun T(
    text: String, size: TextUnit = 14.sp, color: Color = C.text, weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier, num: Boolean = false, maxLines: Int = Int.MAX_VALUE,
) = Text(
    text, modifier = modifier, fontSize = size, color = color, fontWeight = weight,
    style = if (num) tabular else TextStyle.Default, maxLines = maxLines,
    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
)

@Composable
fun Card(modifier: Modifier = Modifier, pad: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(C.surface, RoundedCornerShape(14.dp))
            .border(1.dp, C.border, RoundedCornerShape(14.dp))
            .padding(pad),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun Stat(label: String, value: String, color: Color = C.text, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        T(label, 13.sp, C.muted)
        T(value, 14.sp, color, FontWeight.SemiBold, num = true)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        T(text, 17.sp, C.text, FontWeight.Bold)
        trailing()
    }
}

@Composable
fun Banner(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().background(C.warnBg, RoundedCornerShape(12.dp)).padding(12.dp)) {
        T(text, 13.sp, C.warn)
    }
}

/** A simple line chart. baseline draws a dashed horizontal reference (e.g. your average cost). */
@Composable
fun LineChart(points: List<Pt>, modifier: Modifier, color: Color, strokeWidth: Dp = 2.dp, baseline: Double? = null) {
    Canvas(modifier.heightIn(min = 8.dp)) {
        if (points.size < 2) return@Canvas
        var lo = points.minOf { it.v }; var hi = points.maxOf { it.v }
        if (baseline != null) { lo = minOf(lo, baseline); hi = maxOf(hi, baseline) }
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        val pad = strokeWidth.toPx()
        fun y(v: Double) = (size.height - pad - ((v - lo) / span * (size.height - 2 * pad))).toFloat()
        val n = points.size - 1
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = size.width * i / n
            if (i == 0) path.moveTo(x, y(p.v)) else path.lineTo(x, y(p.v))
        }
        if (baseline != null) {
            drawLine(C.accent, Offset(0f, y(baseline)), Offset(size.width, y(baseline)), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
        }
        drawPath(path, color, style = Stroke(strokeWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun Pill(selected: Boolean, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(10.dp),
        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
            containerColor = if (selected) C.accentBg else Color.Transparent,
            contentColor = if (selected) C.accentText else C.muted,
        ),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
    ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
}
