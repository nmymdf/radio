package com.archiekuo.carhome.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.archiekuo.carhome.pigeon.Kind
import com.archiekuo.carhome.pigeon.Phase
import com.archiekuo.carhome.pigeon.Received
import com.archiekuo.carhome.pigeon.SyncFiles
import com.archiekuo.carhome.pigeon.UiState

/** 飛鴿傳書（車機版）：連線的裝置、傳輸進度、收到的檔案。作者：ArchieKUO */
@Composable
fun PigeonPage(
    s: UiState, received: List<Received>, storageOk: Boolean,
    onBack: () -> Unit, onSync: () -> Unit, onToggle: () -> Unit, onPair: () -> Unit,
    onOpen: (Received) -> Unit, onPermission: () -> Unit,
    usb: com.archiekuo.carhome.pigeon.UsbStatus = com.archiekuo.carhome.pigeon.UsbStatus(), onUsb: () -> Unit = {},
) {
    val online = s.peers.count { it.online }
    PanelFrame("飛鴿傳書", onBack, right = {
        val (txt, bg) = when {
            !s.syncOn -> "同步已關閉" to C.Sub
            !storageOk -> "還沒允許存取檔案" to C.Red
            s.transfer != null -> "傳送中" to C.GreenText
            online > 0 -> "同步中 ・ 已連線 $online 台" to C.GreenText
            else -> "等手機或電腦打開飛鴿傳書" to C.Gold
        }
        Text(txt, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = C.Ink, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = 16.dp, vertical = 4.dp))
    }) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            // ---- 左：連線的裝置＋大按鈕 ----
            Column(Modifier.width(460.dp).fillMaxHeight().card(RoundedCornerShape(24.dp)).padding(horizontal = 26.dp, vertical = 20.dp)) {
                Text("連線的裝置", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.Gold)
                if (s.peers.isEmpty()) {
                    Text("還沒有配對的裝置。\n按下面「配對新裝置」，用手機上的飛鴿傳書掃 QR Code。", fontSize = 22.sp, color = C.Sub, lineHeight = 32.sp, modifier = Modifier.padding(top = 14.dp))
                } else LazyColumn(Modifier.weight(1f)) {
                    items(s.peers, key = { it.id }) { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (p.name.contains("PC", true) || p.name.contains("電腦") || p.name.contains("DESKTOP", true)) Icons.Rounded.Computer else Icons.Rounded.Smartphone, null, tint = C.Gold, modifier = Modifier.size(44.dp))
                            Spacer(Modifier.width(14.dp))
                            Text(p.name, fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Box(Modifier.size(14.dp).clip(CircleShape).background(if (p.online) C.GreenText else C.Dim))
                            Spacer(Modifier.width(8.dp))
                            Text(if (p.online) "已連線" else "沒連線", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (p.online) C.GreenText else C.Sub)
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                    }
                }
                if (s.peers.isEmpty()) Spacer(Modifier.weight(1f))
                if (!storageOk) {
                    BigBtn("允許存取檔案", Icons.Rounded.FolderOpen, gold = true, height = 96, onClick = onPermission)
                } else if (s.syncOn) {
                    BigBtn("立即同步", Icons.Rounded.Sync, gold = true, height = 96, onClick = onSync)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        BigBtn("配對新裝置", Icons.Rounded.QrCode2, height = 70, modifier = Modifier.weight(1f), size = 24, onClick = onPair)
                        BigBtn("關閉同步", Icons.Rounded.PauseCircle, height = 70, modifier = Modifier.weight(1f), size = 24, onClick = onToggle)
                    }
                } else {
                    BigBtn("打開同步", Icons.Rounded.Sync, gold = true, height = 96, onClick = onToggle)
                }
            }
            // ---- 右：進度＋收到的檔案 ----
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.fillMaxWidth().card(RoundedCornerShape(24.dp)).padding(horizontal = 26.dp, vertical = 18.dp)) {
                    val t = s.transfer
                    if (t != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (t.dir.name == "RECV") "正在接收" else "正在傳出", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.Gold)
                            Spacer(Modifier.width(14.dp))
                            Text(t.file, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("${t.percent}%", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                        Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(18.dp).clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.12f))) {
                            Box(Modifier.fillMaxWidth(t.percent / 100f).fillMaxHeight().background(GoldBrush))
                        }
                        Text("${if (t.dir.name == "RECV") "從" else "給"} ${t.peerName} ・ ${SyncFiles.fmtSize(t.done)} / ${SyncFiles.fmtSize(t.total)} ・ 第 ${t.index} 個，共 ${t.count} 個",
                            fontSize = 21.sp, color = C.Sub, modifier = Modifier.padding(top = 8.dp))
                    } else {
                        Text(
                            when {
                                !s.syncOn -> "同步已關閉，按左邊「打開同步」再開"
                                s.phase == Phase.SCANNING -> "正在檢查同步區…"
                                online == 0 || s.netNote.isNotBlank() -> s.netNote.ifBlank { "正在找手機…" }
                                s.resuming -> "上次沒傳完，正在接著傳…"
                                else -> "已連線，按「立即同步」就開始傳" + (if (s.lastSync > 0) " ・ 上次 " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.TAIWAN).format(java.util.Date(s.lastSync)) else "")
                            },
                            fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.White,
                        )
                        Text("車機的同步區：${s.folder} ・ 共 ${s.fileCount} 個檔案", fontSize = 21.sp, color = C.Sub, modifier = Modifier.padding(top = 6.dp))
                    }
                    if (usb.on) Text("收到的歌放到：${usb.label} ・ ${usbText(usb)}", fontSize = 21.sp, color = if (usb.online && usb.error.isBlank()) C.GreenText else C.Gold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp).clickable(onClick = onUsb))
                    if (s.resuming && online == 0) Text("上次沒傳完，連上後會自動接著傳", fontSize = 21.sp, color = C.Gold, modifier = Modifier.padding(top = 6.dp))
                    s.message?.let { Text(it, fontSize = 21.sp, color = if (it.startsWith("這次沒有")) C.Gold else C.GreenText, modifier = Modifier.padding(top = 6.dp)) }
                }
                Column(Modifier.fillMaxWidth().weight(1f).card(RoundedCornerShape(24.dp)).padding(horizontal = 26.dp, vertical = 16.dp)) {
                    Text("收到的檔案（自動分類）", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.Gold)
                    if (received.isEmpty()) Text("還沒有收到檔案。\n歌曲會自動加入「內部音樂」；App 安裝檔會問你要不要安裝。", fontSize = 22.sp, color = C.Sub, lineHeight = 32.sp, modifier = Modifier.padding(top = 12.dp))
                    else LazyColumn(Modifier.fillMaxSize()) {
                        items(received, key = { it.path }) { r ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(kindIcon(r.kind), null, tint = C.Gold, modifier = Modifier.size(44.dp))
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(if (r.kind == Kind.APK && r.apkLabel.isNotBlank()) r.apkLabel else r.name, fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text((if (r.usb) "歌曲，已搬到 USB" else kindText(r.kind)) + " ・ 從 ${r.from} ・ " + java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.TAIWAN).format(java.util.Date(r.time)), fontSize = 20.sp, color = C.Sub, maxLines = 1)
                                }
                                Spacer(Modifier.width(12.dp))
                                BigBtn(when (r.kind) { Kind.APK -> "安裝"; Kind.SONG -> "去聽"; else -> "查看" }, null, gold = r.kind == Kind.APK, height = 60, size = 23, modifier = Modifier.width(120.dp)) { onOpen(r) }
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                        }
                    }
                }
            }
        }
    }
}

private fun kindIcon(k: Kind): ImageVector = when (k) {
    Kind.SONG -> Icons.Rounded.MusicNote
    Kind.APK -> Icons.Rounded.SystemUpdate
    Kind.PHOTO -> Icons.Rounded.Image
    Kind.VIDEO -> Icons.Rounded.Movie
    Kind.OTHER -> Icons.Rounded.Description
}

private fun kindText(k: Kind) = when (k) {
    Kind.SONG -> "歌曲，已加入內部音樂"
    Kind.APK -> "App 安裝檔"
    Kind.PHOTO -> "照片"
    Kind.VIDEO -> "影片"
    Kind.OTHER -> "檔案"
}

@Composable
private fun BigBtn(label: String, icon: ImageVector?, gold: Boolean = false, height: Int, size: Int = 32, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier.height(height.dp).clip(shape)
            .then(if (gold) Modifier.background(GoldBrush) else Modifier.background(Color.White.copy(alpha = 0.06f)).border(1.5.dp, C.Gold.copy(alpha = 0.5f), shape))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = if (gold) C.Ink else Color.White, modifier = Modifier.size((size + 6).dp)); Spacer(Modifier.width(10.dp)) }
        Text(label, fontSize = size.sp, fontWeight = FontWeight.Bold, color = if (gold) C.Ink else Color.White, maxLines = 1)
    }
}

/** 配對：顯示 QR Code，讓手機上的飛鴿傳書掃 */
@Composable
fun PigeonPairPage(qr: Bitmap?, name: String, onBack: () -> Unit) {
    PanelFrame("配對新裝置", onBack) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(500.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(16.dp), contentAlignment = Alignment.Center) {
                if (qr != null) Image(qr.asImageBitmap(), "配對 QR Code", Modifier.fillMaxSize())
                else Text("QR Code 產生失敗", fontSize = 26.sp, color = Color.Black)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                Text("用手機或電腦上的飛鴿傳書掃這個 QR Code", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 44.sp)
                Step("1", "手機連上同一個 Wi-Fi，或車機連著手機的熱點")
                Step("2", "手機打開飛鴿傳書，按「配對」→「掃描」")
                Step("3", "對準左邊的 QR Code，看到「已配對：$name」就好了")
                Text("配對一次就好，以後兩邊打開就會自動找到對方。", fontSize = 22.sp, color = C.Sub, textAlign = TextAlign.Start)
            }
        }
    }
}

@Composable
private fun Step(n: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(GoldBrush), contentAlignment = Alignment.Center) {
            Text(n, fontSize = 26.sp, fontWeight = FontWeight.Black, color = C.Ink)
        }
        Spacer(Modifier.width(16.dp))
        Text(text, fontSize = 26.sp, color = Color.White, lineHeight = 36.sp)
    }
}

/** USB 狀態的一句話 */
fun usbText(u: com.archiekuo.carhome.pigeon.UsbStatus): String = when {
    !u.on -> "沒有打開"
    u.error.isNotBlank() -> u.error
    !u.online -> "USB 沒插好" + (if (u.waiting > 0) "，${u.waiting} 首等著搬" else "")
    u.waiting > 0 -> "還有 ${u.waiting} 首要搬"
    else -> "USB 已插好"
}

/** 選收到的歌要放到 USB 的哪個資料夾 */
@Composable
fun UsbFolderPage(
    list: List<com.archiekuo.carhome.pigeon.UsbFolder>?, u: com.archiekuo.carhome.pigeon.UsbStatus, current: String,
    onPick: (String) -> Unit, onOff: () -> Unit, onBack: () -> Unit,
) {
    PanelFrame("收到的歌曲放到 USB", onBack) {
        Column(Modifier.fillMaxSize().padding(horizontal = 60.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (u.on) Row(Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(horizontal = 26.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("現在放到：${u.label}", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(usbText(u), fontSize = 22.sp, color = if (u.online && u.error.isBlank()) C.GreenText else C.Gold)
                }
                BigBtn("不放 USB", null, height = 62, size = 24, modifier = Modifier.width(170.dp), onClick = onOff)
            }
            Text("點一個資料夾，以後收到的歌就自動搬到那裡：", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = C.Gold)
            when {
                list == null -> Text("正在找 USB 裡的資料夾…", fontSize = 26.sp, color = Color.White)
                list.isEmpty() -> Text("找不到 USB。\n請把隨身碟插到車機上，等幾秒再回來這一頁。", fontSize = 26.sp, color = Color.White, lineHeight = 38.sp)
                else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list, key = { it.path }) { f ->
                        val on = f.path == current
                        Row(Modifier.fillMaxWidth().height(92.dp).card(RoundedCornerShape(20.dp), alpha = if (on) 1f else 0.38f).clickable { onPick(f.path) }.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (f.isNew) Icons.Rounded.CreateNewFolder else Icons.Rounded.Folder, null, tint = C.Gold, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.width(18.dp))
                            Text(f.title, fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(14.dp))
                            Text(if (f.isNew) "新資料夾" else "${f.songs} 首歌", fontSize = 24.sp, color = C.Gold)
                            if (on) { Spacer(Modifier.width(12.dp)); Icon(Icons.Rounded.CheckCircle, null, tint = C.GreenText, modifier = Modifier.size(34.dp)) }
                        }
                    }
                }
            }
        }
    }
}
