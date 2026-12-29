package lab.mousecontrol

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal data class TimelineSample(val elapsedMs: Long, val position: MotionPoint)

@Composable
internal fun MotionTimeline(samples: List<TimelineSample>, sampledCursor: Boolean, modifier: Modifier) {
    val intervals = samples.zipWithNext { previous, current -> current.elapsedMs - previous.elapsedMs }
    val endMs = (samples.lastOrNull()?.elapsedMs ?: 0L).coerceAtLeast(1000L)
    val maxGap = intervals.maxOrNull()
    val xColor = Color(0xFF246B60)
    val yColor = Color(0xFF644293)
    val gapColor = Color(0xFF94601C)
    val chartModifier = Modifier.fillMaxWidth().background(Color(0xFFF4F7F9), RoundedCornerShape(8.dp))
    val labelStyle = MaterialTheme.typography.bodySmall

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val label = if (sampledCursor) "Cursor displacement (px)" else "Cumulative position"
            val last = samples.lastOrNull()?.position
            Text(label, style = labelStyle)
            Text(last?.let { "X ${it.x}" } ?: "X", color = xColor, style = labelStyle)
            Text(last?.let { "Y ${it.y}" } ?: "Y", color = yColor, style = labelStyle)
        }
        Canvas(chartModifier.weight(2f)) {
            val minPosition = minOf(0L, samples.minOfOrNull { minOf(it.position.x, it.position.y) } ?: 0L)
            val maxPosition = maxOf(0L, samples.maxOfOrNull { maxOf(it.position.x, it.position.y) } ?: 0L)
            val top = 6.dp.toPx().coerceAtMost(size.height / 2f)
            val bottom = size.height - top
            fun timeX(ms: Long) = size.width * (ms.toFloat() / endMs)
            fun positionY(value: Long) = bottom - (bottom - top) *
                ((value - minPosition).toFloat() / (maxPosition - minPosition).coerceAtLeast(1L))
            drawLine(Color(0xFFA8B5C0), Offset(0f, positionY(0)), Offset(size.width, positionY(0)))

            fun drawAxis(color: Color, coordinate: (MotionPoint) -> Long) {
                for ((previous, current) in samples.zipWithNext()) {
                    val before = Offset(timeX(previous.elapsedMs), positionY(coordinate(previous.position)))
                    val after = Offset(timeX(current.elapsedMs), positionY(coordinate(current.position)))
                    val corner = Offset(after.x, before.y)
                    drawLine(color, before, corner, strokeWidth = 2.dp.toPx())
                    drawLine(color, corner, after, strokeWidth = 2.dp.toPx())
                }
            }
            drawAxis(xColor) { it.x }
            drawAxis(yColor) { it.y }
        }
        val gapType = if (sampledCursor) "Cursor sample gaps" else "Simulator step gaps"
        val gapLabel = if (maxGap == null) {
            "$gapType · Run a test to collect samples"
        } else {
            "$gapType · ${intervals.minOrNull()}–$maxGap ms"
        }
        Text(gapLabel, color = gapColor, style = labelStyle)
        Canvas(chartModifier.weight(1f)) {
            val baseline = size.height
            val height = (baseline - 6.dp.toPx()).coerceAtLeast(0f)
            val gapScale = (maxGap ?: 0L).coerceAtLeast(1L)
            for ((index, gap) in intervals.withIndex()) {
                val left = size.width * (samples[index].elapsedMs.toFloat() / endMs)
                val right = size.width * (samples[index + 1].elapsedMs.toFloat() / endMs)
                val y = baseline - height * (gap.toFloat() / gapScale)
                drawLine(gapColor, Offset(left, y), Offset(right, y), strokeWidth = 2.dp.toPx())
                drawLine(gapColor, Offset(right, y), Offset(right, baseline))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0 ms", style = labelStyle)
            Text("Elapsed time", style = labelStyle)
            Text("$endMs ms", style = labelStyle)
        }
    }
}
