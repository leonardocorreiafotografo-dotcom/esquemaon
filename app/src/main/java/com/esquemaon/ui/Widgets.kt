package com.esquemaon.ui

import com.esquemaon.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle

/** Grupo de fichas (chips) de escolha única ou múltipla. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipGroup(items: List<T>, selected: Set<T>, label: (T) -> String, onToggle: (T) -> Unit, friend: Boolean = false) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { it0 ->
            val on = it0 in selected
            FilterChip(
                selected = on,
                onClick = { onToggle(it0) },
                label = { Text(label(it0)) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Eo.Bg, labelColor = Eo.Text2,
                    selectedContainerColor = if (friend) Eo.Friend else Eo.On,
                    selectedLabelColor = if (friend) Color.White else Eo.Bg,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true, selected = on, borderColor = Eo.Border, selectedBorderColor = if (friend) Eo.Friend else Eo.On,
                ),
            )
        }
    }
}

/** Foto redonda (ou a inicial do apelido enquanto a foto não chega). */
@Composable
fun Avatar(bytes: ByteArray?, name: String, size: Dp, ring: Color = Eo.On, ringWidth: Dp = 2.dp) {
    val bmp = remember(bytes) { Photos.decode(bytes) }
    Box(
        Modifier.size(size).clip(CircleShape).background(Eo.Card).border(BorderStroke(ringWidth, ring), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        else BasicText(name.take(1).uppercase(), style = TextStyle(color = Eo.Text2, fontSize = (size.value / 2.5f).sp))
    }
}

fun fmt(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}
