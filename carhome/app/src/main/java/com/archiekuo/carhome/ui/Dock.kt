package com.archiekuo.carhome.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 下面一排七個方塊的預設功能 */
enum class Role(val label: String, val icon: ImageVector) {
    SHIELD("神盾", Icons.Rounded.Shield),
    YOUTUBE("YouTube", Icons.Rounded.SmartDisplay),
    NAV("導航", Icons.Rounded.Navigation),
    PHONE("藍牙電話", Icons.Rounded.Phone),
    SETTINGS("設定", Icons.Rounded.Settings),
    APPS("所有 App", Icons.Rounded.Apps),
    OEM("原廠桌面", Icons.Rounded.Home),
    /** v0.8 新增（放在最後，舊的方塊設定才不會亂掉；畫面上排在第 4 個） */
    PIGEON("飛鴿傳書", Icons.Rounded.Send),
    /** v2.7 新增 */
    CLEAN("清記憶體", Icons.Rounded.CleaningServices),
}

/** 下方方塊的排列順序 */
val DockOrder = listOf(Role.SHIELD, Role.YOUTUBE, Role.NAV, Role.PIGEON, Role.PHONE, Role.SETTINGS, Role.APPS, Role.CLEAN, Role.OEM)

/** on：神盾開著（綠色）／關著（灰色）／null＝一般 */
data class TileUi(val role: Role, val label: String, val appIcon: ImageBitmap?, val on: Boolean? = null, val badge: String? = null)

@Composable
fun Dock(tiles: List<TileUi>, onTap: (Int) -> Unit, onLong: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(112.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.forEachIndexed { i, t ->
          Box(Modifier.weight(1f).fillMaxHeight()) {
            Column(
                Modifier.fillMaxSize()
                    .then(
                        if (t.on == true) Modifier.clip(RoundedCornerShape(20.dp)).background(Brush.verticalGradient(listOf(Color(0xFF2F8F5A), Color(0xFF1D5C3A))))
                            .border(1.5.dp, C.GreenText, RoundedCornerShape(20.dp))
                        else Modifier.card(RoundedCornerShape(20.dp), tileBrush())
                    )
                    .clickAndHold(onClick = { onTap(i) }, onLong = { onLong(i) }),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                if (t.appIcon != null) Image(t.appIcon, null, Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)))
                else Icon(t.role.icon, null, tint = when (t.on) { true -> Color.White; false -> C.Sub; else -> C.Gold }, modifier = Modifier.size(46.dp))
                Spacer(Modifier.height(8.dp))
                Text(t.label, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 3.dp))
            }
            if (t.badge != null) Text(
                t.badge, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = C.Ink,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 10.dp).clip(RoundedCornerShape(12.dp)).background(C.GreenText).padding(horizontal = 9.dp),
            )
          }
        }
    }
}
