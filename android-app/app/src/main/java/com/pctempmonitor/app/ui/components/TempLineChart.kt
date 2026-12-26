package com.pctempmonitor.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.pctempmonitor.app.model.TelemetryPoint
import com.pctempmonitor.app.ui.LocalInstrumentColors
import com.pctempmonitor.app.ui.Space

@Composable
fun TempLineChart(
    points: List<TelemetryPoint>,
    modifier: Modifier = Modifier
) {
    val inst = LocalInstrumentColors.current
    val gridColor = inst.hairline.copy(alpha = 0.7f)
    val latest = points.lastOrNull()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, inst.hairline)
    ) {
        Column(modifier = Modifier.padding(Space.lg)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Last 60 seconds",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "0–100°C / %",
                    style = MaterialTheme.typography.labelSmall,
                    color = inst.mutedInk
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Space.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(132.dp)
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val w = size.width
                        val h = size.height

                        // Minimal horizontal scaffolding: baseline, 50, 100
                        drawLine(gridColor, Offset(0f, h), Offset(w, h), strokeWidth = 1f)
                        drawLine(gridColor.copy(alpha = 0.4f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1f)
                        drawLine(gridColor.copy(alpha = 0.4f), Offset(0f, 0f), Offset(w, 0f), strokeWidth = 1f)

                        if (points.size < 2) return@Canvas
                        val minT = points.first().timeMs
                        val maxT = points.last().timeMs.coerceAtLeast(minT + 1)
                        val span = (maxT - minT).toFloat()

                        fun drawSeries(color: Color, strokePx: Float, selector: (TelemetryPoint) -> Float?) {
                            val linePath = Path()
                            var started = false
                            var lastPt: Offset? = null
                            points.forEach { pt ->
                                val v = selector(pt) ?: return@forEach
                                val x = ((pt.timeMs - minT) / span) * w
                                val y = h * (1f - (v.coerceIn(0f, 100f) / 100f))
                                if (!started) {
                                    linePath.moveTo(x, y)
                                    started = true
                                } else {
                                    linePath.lineTo(x, y)
                                }
                                lastPt = Offset(x, y)
                            }
                            if (started) {
                                drawPath(
                                    linePath,
                                    color = color,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                                lastPt?.let { end ->
                                    drawCircle(color = color, radius = strokePx * 1.45f, center = end)
                                }
                            }
                        }

                        drawSeries(inst.loadLine.copy(alpha = 0.65f), 2.5f) { it.gpuUsage }
                        drawSeries(inst.gpuLine, 4.5f) { it.gpuTemp }
                        drawSeries(inst.cpuLine, 4.5f) { it.cpuTemp }
                    }

                    if (points.size < 2) {
                        Text(
                            "Waiting for samples",
                            style = MaterialTheme.typography.labelSmall,
                            color = inst.mutedInk,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }

                // Direct series readout column replacing box legend
                Column(
                    modifier = Modifier.padding(start = Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                    horizontalAlignment = Alignment.End
                ) {
                    DirectLabel("CPU", latest?.cpuTemp?.let { "${it.toInt()}°" } ?: "--", inst.cpuLine)
                    DirectLabel("GPU", latest?.gpuTemp?.let { "${it.toInt()}°" } ?: "--", inst.gpuLine)
                    DirectLabel("Load", latest?.gpuUsage?.let { "${it.toInt()}%" } ?: "--", inst.loadLine)
                }
            }
        }
    }
}

@Composable
private fun DirectLabel(name: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.End) {
        Text(name, style = MaterialTheme.typography.labelSmall, color = color)
        Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
