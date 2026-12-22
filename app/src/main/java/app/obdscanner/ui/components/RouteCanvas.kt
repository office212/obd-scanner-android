package app.obdscanner.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.obdscanner.ui.theme.AppColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

data class LatLon(val lat: Double, val lon: Double)

/**
 * Draws a GPS track without any map tiles. Fully offline: no tile server ever learns where you drove.
 * (An optional offline basemap is listed in the roadmap.)
 */
@Composable
fun RouteCanvas(path: List<LatLon>, idleStops: List<LatLon>, modifier: Modifier = Modifier, height: Dp = 220.dp) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        val all = path + idleStops
        if (all.isEmpty()) return@Canvas
        val midLat = all.map { it.lat }.average()
        val kx = cos(midLat * PI / 180)
        val xs = all.map { it.lon * kx }
        val ys = all.map { it.lat }
        val minX = xs.min(); val maxX = xs.max(); val minY = ys.min(); val maxY = ys.max()
        val pad = 24.dp.toPx()
        val span = max(max(maxX - minX, maxY - minY), 1e-5)
        val scale = minOf((size.width - 2 * pad) / span, (size.height - 2 * pad) / span)
        val offX = (size.width - (maxX - minX) * scale) / 2
        val offY = (size.height - (maxY - minY) * scale) / 2
        fun pt(p: LatLon) = Offset((offX + (p.lon * kx - minX) * scale).toFloat(), (size.height - offY - (p.lat - minY) * scale).toFloat())

        val step = size.width / 6
        for (i in 1 until 6) drawLine(grid, Offset(step * i, 0f), Offset(step * i, size.height), 1f)
        if (path.size >= 2) {
            val p = Path()
            path.forEachIndexed { i, ll -> val o = pt(ll); if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
            drawPath(p, AppColors.Info, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        path.firstOrNull()?.let { drawCircle(AppColors.Good, 7.dp.toPx(), pt(it)) }
        path.lastOrNull()?.let { drawCircle(AppColors.Bad, 7.dp.toPx(), pt(it)) }
        idleStops.forEach { drawCircle(AppColors.Idle, 6.dp.toPx(), pt(it)) }
    }
}
