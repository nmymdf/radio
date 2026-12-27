package com.archiekuo.carhome.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.archiekuo.carhome.location.Weather
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** 每秒更新的現在時間 */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000L - now % 1000L) } }
    return now
}

@Composable
fun TopBar(now: Long, online: Boolean, road: String?, roadStale: Boolean, speed: Float?, navLabel: String? = null, onNav: () -> Unit = {}) {
    val date = remember(now / 60000) { SimpleDateFormat("M 月 d 日 EEEE", Locale.TAIWAN).format(Date(now)) }
    // 三段各自固定：左邊日期網路、正中間作者（對齊音樂卡）、右邊路名車速（對齊導航按鈕），誰變長都不會擠到別人
    Box(Modifier.fillMaxWidth().height(44.dp)) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(date, fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (online) Icons.Rounded.Wifi else Icons.Rounded.WifiOff, null, tint = if (online) C.GreenText else C.Red, modifier = Modifier.size(24.dp))
                // 導航中只留圖示，位置讓給「回導航」
                if (navLabel == null) {
                    Spacer(Modifier.width(6.dp))
                    Text(if (online) "網路已連線" else "沒有網路", fontSize = 22.sp, color = if (online) C.GreenText else C.Red, maxLines = 1)
                }
            }
            if (navLabel != null) Row(
                Modifier.height(38.dp).clip(RoundedCornerShape(19.dp)).background(C.Gold.copy(alpha = 0.15f))
                    .border(1.5.dp, C.Gold, RoundedCornerShape(19.dp)).clickable(onClick = onNav).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Navigation, null, tint = C.Gold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("回導航", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = C.Gold, maxLines = 1)
            }
        }
        Box(Modifier.align(Alignment.Center)) { AuthorLine(27.sp) }
        Row(Modifier.align(Alignment.CenterEnd).width(446.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            Icon(Icons.Rounded.Place, null, tint = C.Gold, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(6.dp))
            RoadText(road ?: "正在找路名…", if (roadStale) "（未更新）" else "", Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.clip(RoundedCornerShape(18.dp)).background(GoldBrush).padding(horizontal = 14.dp, vertical = 3.dp)) {
                Text(if (speed != null) "${speed.toInt()} km/h" else "-- km/h", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.Ink, maxLines = 1)
            }
        }
    }
}

/** 路名放不下時：先縮小一點，再放不下就只留路名、不寫區名 */
@Composable
private fun RoadText(road: String, note: String, modifier: Modifier) {
    val m = androidx.compose.ui.text.rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val max = constraints.maxWidth
        val (text, size) = remember(road, note, max) {
            val short = road.substringAfter("・", road).trim()
            var got: Pair<String, Int>? = null
            for (t in listOf(road + note, short + note, short).distinct()) for (z in listOf(29, 26, 24)) if (got == null &&
                m.measure(t, androidx.compose.ui.text.TextStyle(fontSize = z.sp, fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false).size.width <= max) got = t to z
            got ?: (short to 24)
        }
        Text(text, fontSize = size.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

private val dirNames = listOf("北", "東北", "東", "東南", "南", "西南", "西", "西北")
fun headingText(h: Float?): String {
    if (h == null) return "等待 GPS"
    val d = ((h % 360) + 360) % 360
    return "${dirNames[((d + 22.5f) / 45f).toInt() % 8]} ${d.toInt()}°"
}

/**
 * 時鐘＋指南針共用一個圓。
 * mode：0＝時鐘＋指南針、1＝大字時鐘、2＝大字指南針；點一下換、長按打開神盾。
 */
@Composable
fun ClockCompass(now: Long, heading: Float?, mode: Int = 0, diameter: Int = 300, onTap: (() -> Unit)? = null, onLong: (() -> Unit)? = null) {
    val time = remember(now / 1000) { SimpleDateFormat("HH:mm", Locale.TAIWAN).format(Date(now)) }
    val k = diameter / 300f
    val click = if (onTap != null) Modifier.clip(CircleShape).clickAndHold(onClick = onTap, onLong = onLong ?: {}) else Modifier
    Box(Modifier.size(diameter.dp).then(click), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(if (Look.black) Color(0xE6050505) else Color(0xBF0A1030), r - 2.dp.toPx(), c)
            drawCircle(C.Gold.copy(alpha = 0.7f), r - 2.dp.toPx(), c, style = Stroke(2.dp.toPx()))
            if (mode == 1) return@Canvas // 大字時鐘：只有外圈
            drawCircle(C.Gold.copy(alpha = 0.25f), r * 0.64f, c, style = Stroke(1.dp.toPx()))
            for (d in 0 until 360 step 10) {
                val a = Math.toRadians(d.toDouble())
                val r1 = r * 0.947f
                val r2 = when { d % 90 == 0 -> r * 0.867f; d % 30 == 0 -> r * 0.893f; else -> r * 0.913f }
                drawLine(
                    C.Gold.copy(alpha = if (d % 90 == 0) 1f else 0.55f),
                    Offset(c.x + r1 * sin(a).toFloat(), c.y - r1 * cos(a).toFloat()),
                    Offset(c.x + r2 * sin(a).toFloat(), c.y - r2 * cos(a).toFloat()),
                    strokeWidth = (if (d % 90 == 0) 3f else 1.5f).dp.toPx(),
                )
            }
            if (heading != null) {
                rotate(heading, c) {
                    val p = Path().apply {
                        moveTo(c.x, c.y - r * 0.987f)
                        lineTo(c.x - 7.dp.toPx() * k, c.y - r * 0.827f)
                        lineTo(c.x + 7.dp.toPx() * k, c.y - r * 0.827f)
                        close()
                    }
                    drawPath(p, C.Gold)
                }
            }
        }
        if (mode != 1) {
            // 東南西北
            listOf(0 to "北", 90 to "東", 180 to "南", 270 to "西").forEach { (d, t) ->
                val a = Math.toRadians(d.toDouble())
                Text(
                    t, fontSize = (24 * k).sp, fontWeight = FontWeight.Bold, color = if (d == 0) Color(0xFFFF8A5C) else C.Gold,
                    modifier = Modifier.offset(x = (112 * k * sin(a)).dp, y = (-112 * k * cos(a)).dp),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            when (mode) {
                1 -> {
                    Text(time, fontSize = (90 * k).sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = (90 * k).sp, maxLines = 1)
                    val date = remember(now / 60000) { SimpleDateFormat("M 月 d 日 EEEE", Locale.TAIWAN).format(Date(now)) }
                    Text(date, fontSize = (22 * k).sp, color = C.Sub, maxLines = 1, modifier = Modifier.padding(top = (10 * k).dp))
                }
                2 -> {
                    val (dir, deg) = headingParts(heading)
                    Text(dir, fontSize = (64 * k).sp, fontWeight = FontWeight.Black, color = C.Gold, lineHeight = (66 * k).sp, maxLines = 1)
                    Text(deg, fontSize = (30 * k).sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, modifier = Modifier.padding(top = (6 * k).dp))
                }
                else -> {
                    Text(time, fontSize = (69 * k).sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = (72 * k).sp, maxLines = 1)
                    Text(headingText(heading), fontSize = (25 * k).sp, fontWeight = FontWeight.Bold, color = C.Gold, maxLines = 1, modifier = Modifier.padding(top = (6 * k).dp))
                }
            }
        }
    }
}

/** 大字指南針用：「東北」和「45°」分開 */
fun headingParts(h: Float?): Pair<String, String> {
    if (h == null) return "等待" to "GPS 訊號"
    val d = ((h % 360) + 360) % 360
    return dirNames[((d + 22.5f) / 45f).toInt() % 8] to "${d.toInt()}°"
}

@Composable
fun WeatherCard(w: Weather?, place: String?, online: Boolean, width: Int = 360, onClick: () -> Unit = {}) {
    Row(
        Modifier.width(width.dp).height(154.dp).card().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (w == null) {
            Icon(Icons.Rounded.Cloud, null, tint = C.Sub, modifier = Modifier.size(64.dp))
            Text(if (online) "天氣載入中…" else "沒有網路，暫時看不到天氣", fontSize = 24.sp, color = C.Sub)
            return@Row
        }
        val (icon, tint) = weatherIcon(w.kind)
        Icon(icon, w.text, tint = tint, modifier = Modifier.size(72.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${w.temp}°", fontSize = 62.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 62.sp)
                Spacer(Modifier.width(12.dp))
                Text(w.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, modifier = Modifier.padding(bottom = 8.dp))
            }
            w.rain?.let { Text("降雨 $it%", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.Sub, maxLines = 1, modifier = Modifier.padding(top = 6.dp)) }
        }
    }
}

/** 天氣圖示和顏色 */
fun weatherIcon(kind: String): Pair<androidx.compose.ui.graphics.vector.ImageVector, Color> = when (kind) {
    "sun" -> Icons.Rounded.WbSunny to C.Gold
    "partly" -> Icons.Rounded.WbCloudy to C.GoldLight
    "rain" -> Icons.Rounded.Umbrella to Color(0xFF8FB4FF)
    "storm" -> Icons.Rounded.Thunderstorm to Color(0xFFFFD36A)
    "snow" -> Icons.Rounded.AcUnit to Color(0xFFDFE6FF)
    "fog" -> Icons.Rounded.Dehaze to Color(0xFFDFE6FF)
    else -> Icons.Rounded.Cloud to Color(0xFFDFE6FF)
}
