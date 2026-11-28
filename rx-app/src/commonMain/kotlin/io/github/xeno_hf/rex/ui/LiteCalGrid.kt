package io.github.xeno_hf.rex.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import io.github.xeno_hf.rex.Tuning
import xb.calui.*
import xb.tune.*

@Composable internal expect fun AracerRealIcon(itemKey: String, locked: Boolean, enabled: Boolean)

@Composable internal fun LiteCalMenu(work: Tuning.Work, host: CalHost, selIdx: Int = 0, onSelIdx: (Int) -> Unit = {}, onOpenAiTune: () -> Unit = {}, onPick: (CalItems.Item) -> Unit) {
    val lang = when (Strings.lang) { Strings.Lang.VI -> "vi-VN"; Strings.Lang.ZH_HANT -> "zh-TW"; Strings.Lang.ZH_HANS -> "zh-CN"; Strings.Lang.JA -> "ja-JP"; else -> "en-US" }
    val groups = remember(work, lang) { build6Groups(work, lang) }
    
    val curItems = groups.getOrNull(selIdx)?.second.orEmpty()
    val isEngineGroup = selIdx == 0 || (groups.getOrNull(selIdx)?.first?.contains("Engine", true) == true)
    val autoTuneIdx = curItems.indexOfFirst { it.key.contains("AutoTune", true) }

    Row(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(0.20f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            groups.forEachIndexed { idx, (gName, _) ->
                val active = idx == selIdx
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (active) RxColors.brand else RxColors.brand.copy(alpha = 0.10f)).border(1.dp, if (active) RxColors.brand else RxColors.line, RoundedCornerShape(12.dp)).clickable { onSelIdx(idx) }.padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(gName, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold, color = if (active) Color.White else RxColors.text, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 14.sp)
                }
            }
        }
        LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.weight(0.80f).fillMaxHeight(), contentPadding = PaddingValues(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isEngineGroup && autoTuneIdx >= 0) {
                items(curItems.subList(0, autoTuneIdx + 1), key = { it.key }) { it ->
                    val (ready, locked) = checkItemAccess(work, host, it)
                    val borderCol = when { locked -> Color(0xFFF59E0B); !ready -> Color(0xFF334155); else -> RxColors.brand }
                    Column(Modifier.fillMaxWidth().clickable(enabled = ready) { onPick(it) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).border(1.8.dp, borderCol, RoundedCornerShape(12.dp))) { AracerRealIcon(it.key, locked, ready) }
                        Spacer(Modifier.height(4.dp))
                        Text(viCalName(it.key, lang), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (ready) RxColors.text else RxColors.muted, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp)
                    }
                }
                item(key = "ai_smart_autotune_card") {
                    Column(Modifier.fillMaxWidth().clickable { onOpenAiTune() }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).border(1.8.dp, RxColors.brand, RoundedCornerShape(12.dp))) {
                            Box(Modifier.fillMaxSize().graphicsLayer(scaleX = 1.08f, scaleY = 1.08f)) { AracerRealIcon("CalItem_AutoTunePro", locked = false, enabled = true) }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("AI Auto-Tune", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp)
                    }
                }
                items(curItems.subList(autoTuneIdx + 1, curItems.size), key = { it.key }) { it ->
                    val (ready, locked) = checkItemAccess(work, host, it)
                    val borderCol = when { locked -> Color(0xFFF59E0B); !ready -> Color(0xFF334155); else -> RxColors.brand }
                    Column(Modifier.fillMaxWidth().clickable(enabled = ready) { onPick(it) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).border(1.8.dp, borderCol, RoundedCornerShape(12.dp))) { AracerRealIcon(it.key, locked, ready) }
                        Spacer(Modifier.height(4.dp))
                        Text(viCalName(it.key, lang), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (ready) RxColors.text else RxColors.muted, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp)
                    }
                }
            } else {
                items(curItems, key = { it.key }) { it ->
                    val (ready, locked) = checkItemAccess(work, host, it)
                    val borderCol = when { locked -> Color(0xFFF59E0B); !ready -> Color(0xFF334155); else -> RxColors.brand }
                    Column(Modifier.fillMaxWidth().clickable(enabled = ready) { onPick(it) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).border(1.8.dp, borderCol, RoundedCornerShape(12.dp))) { AracerRealIcon(it.key, locked, ready) }
                        Spacer(Modifier.height(4.dp))
                        Text(viCalName(it.key, lang), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (ready) RxColors.text else RxColors.muted, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp)
                    }
                }
            }
        }
    }
}


