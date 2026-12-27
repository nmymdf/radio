package com.archiekuo.carhome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archiekuo.carhome.media.CarSound

/** 沒有聲音時：打開就自動處理，結果用大字列出來，拍照就看得懂卡在哪裡 */
@Composable
fun SoundPage(s: CarSound, onRun: () -> Unit, onLocal: () -> Unit, onFactory: () -> Unit, onBack: () -> Unit) {
    val steps by s.steps.collectAsStateWithLifecycle(); val busy by s.busy.collectAsStateWithLifecycle(); val ev by s.events.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { onRun() }
    PanelFrame("沒有聲音", onBack) {
        Row(Modifier.fillMaxWidth().height(92.dp).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Big(if (busy) "處理中…" else "再處理一次", true, Modifier.weight(1f)) { if (!busy) onRun() }
            Big("放內部音樂", false, Modifier.weight(1f), onLocal)
            Big("打開原廠音樂", false, Modifier.weight(1f), onFactory)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            steps.forEach { x ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).card(RoundedCornerShape(16.dp)).padding(horizontal = 22.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when (x.good) { true -> "✓"; false -> "✕"; null -> "？" }, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = if (x.good == false) Color(0xFFFF7A7A) else C.Gold, modifier = Modifier.width(46.dp))
                    Text(x.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.width(180.dp))
                    Text(x.text, fontSize = 22.sp, color = C.Sub, modifier = Modifier.weight(1f))
                }
            }
            if (!busy && steps.isNotEmpty()) Text("有聽到「叮咚」就好了，按「放內部音樂」。沒聽到，按「打開原廠音樂」放一首歌，並把這一頁拍照給 Claude。", fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = C.Gold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
            Text("最近的紀錄", fontSize = 22.sp, color = Color.White, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
            ev.forEach { Text(it, fontSize = 19.sp, lineHeight = 27.sp, color = C.Sub, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) }
        }
    }
}

@Composable
private fun Big(t: String, gold: Boolean, m: Modifier, onClick: () -> Unit) = Box(
    m.fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(if (gold) C.Gold else Color(0xFF26336B)).clickable(onClick = onClick), contentAlignment = Alignment.Center,
) { Text(t, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (gold) C.Ink else Color.White) }
