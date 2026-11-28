package io.github.xeno_hf.rex.ui

import io.github.xeno_hf.rex.res.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun MonitorTabChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = RxColors.card,
            labelColor = RxColors.muted,
            selectedContainerColor = RxColors.brand.copy(alpha = 0.88f),
            selectedLabelColor = Color.White
        ),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) RxColors.brandInk else RxColors.line
        ),
        modifier = modifier
    )
}

@Composable
fun MonitorScreen(startTab: String? = null) {
    val isVi = (Strings.lang == Strings.Lang.VI)
    var page by rememberSaveable { mutableStateOf(if (startTab.equals("channels", ignoreCase = true)) 1 else 0) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MonitorTabChip("Log View", page == 0, { page = 0 }, Modifier.padding(end = 6.dp))
            MonitorTabChip(stringResource(R.string.tab_channels), page == 1, { page = 1 }, Modifier.padding(end = 6.dp))
            MonitorTabChip(if (isVi) "Mã lỗi" else "Malf.Code", page == 2, { page = 2 }, Modifier.padding(end = 6.dp))
            MonitorTabChip(if (isVi) "Chẩn đoán" else "Diagnostics", page == 3, { page = 3 })
        }
        Box(Modifier.weight(1f)) {
            when (page) {
                0 -> ScopeScreen()
                1 -> ChannelsScreen()
                2 -> Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) { MalfPane() }
                3 -> Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) { DiagPane() }
            }
        }
    }
}