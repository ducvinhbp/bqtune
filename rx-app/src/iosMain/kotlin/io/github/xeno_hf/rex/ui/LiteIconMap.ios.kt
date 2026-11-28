package io.github.xeno_hf.rex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal actual fun AracerRealIcon(itemKey: String, locked: Boolean, enabled: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RxColors.card, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = itemKey.removePrefix("CalItem_").take(4).uppercase(),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (enabled && !locked) RxColors.brand else RxColors.muted
        )
    }
}
