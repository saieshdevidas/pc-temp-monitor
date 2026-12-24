package com.pctempmonitor.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pctempmonitor.app.model.TelemetryPoint

@Composable
fun TempLineChart(
    points: List<TelemetryPoint>,
    modifier: Modifier = Modifier
) {
    val cpuColor = Color(0xFF4CE0B3)
    val gpuColor = Color(0xFF6BB2FF)
    val loadColor = Color(0xFFFFB443)
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Thermal Curve (60s)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LegendDot("CPU°C", cpuColor)
                    LegendDot("GPU°C", gpuColor)
                    LegendDot("GPU%", loadColor)
                }
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
                    .padding(top = 12.dp)
            ) {
                val w = size.width
                val h = size.height
                for (i in 0..4) {
                    val y = h * (i / 4f)
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                }
                if (points.size < 2) return@Canvas
                val minT = points.first().timeMs
                val maxT = points.last().timeMs.coerceAtLeast(minT + 1)
                val span = (maxT - minT).toFloat()

                fun drawSeries(color: Color, fill: Boolean, selector: (TelemetryPoint) -> Float?) {
                    val linePath = Path()
                    val fillPath = Path()
                    var started = false
                    var lastX = 0f
                    var firstX = 0f
                    points.forEach { pt ->
                        val v = selector(pt) ?: return@forEach
                        val x = ((pt.timeMs - minT) / span) * w
                        val y = h * (1f - (v.coerceIn(0f, 100f) / 100f))
                        if (!started) {
                            firstX = x
                            linePath.moveTo(x, y)
                            if (fill) {
                                fillPath.moveTo(x, h)
                                fillPath.lineTo(x, y)
                            }
                            started = true
                        } else {
                            linePath.lineTo(x, y)
                            if (fill) fillPath.lineTo(x, y)
                        }
                        lastX = x
                    }
                    if (started) {
                        if (fill) {
                            fillPath.lineTo(lastX, h)
                            fillPath.lineTo(firstX, h)
                            fillPath.close()
                            drawPath(
                                fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(color.copy(alpha = 0.24f), Color.Transparent),
                                    startY = 0f,
                                    endY = h
                                )
                            )
                        }
                        drawPath(linePath, color, style = Stroke(width = 4f, cap = StrokeCap.Round))
                    }
                }

                drawSeries(loadColor, false) { it.gpuUsage }
                drawSeries(gpuColor, true) { it.gpuTemp }
                drawSeries(cpuColor, true) { it.cpuTemp }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Text(
        text = "● $label",
        color = color,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium
    )
}
