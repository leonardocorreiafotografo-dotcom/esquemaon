package com.esquemaon.ui

import com.esquemaon.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Lens

/** Bloco (card) padrão: fundo #181A20 com borda sutil #262932. */
@Composable
fun EoCard(modifier: Modifier = Modifier, elevated: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = if (elevated) Eo.Elev else Eo.Card),
        border = BorderStroke(1.dp, if (elevated) Eo.On.copy(alpha = 0.18f) else Eo.Border),
        elevation = CardDefaults.cardElevation(defaultElevation = if (elevated) 10.dp else 3.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

/** Botão principal (verde "ON", texto escuro). */
@Composable
fun EoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    friend: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (friend) Eo.Friend else Eo.On,
            contentColor = if (friend) Color.White else Eo.Bg,
            disabledContainerColor = Eo.Border,
            disabledContentColor = Eo.Text2,
        ),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

/** Botão secundário (só contorno). */
@Composable
fun EoGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Eo.Border),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Eo.Text, disabledContentColor = Eo.Text2),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text)
    }
}

/** Título de seção com ícone. */
@Composable
fun SectionTitle(text: String, icon: ImageVector, friend: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
        Icon(icon, contentDescription = null, tint = if (friend) Eo.Friend else Eo.On, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Eo.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Linha com título, explicação e chave liga/desliga. */
@Composable
fun EoSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Eo.Text, fontSize = 15.sp)
            if (subtitle.isNotEmpty()) Text(subtitle, color = Eo.Text2, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Eo.Bg,
                checkedTrackColor = Eo.On,
                uncheckedThumbColor = Eo.Text2,
                uncheckedTrackColor = Eo.Border,
                uncheckedBorderColor = Eo.Border,
            ),
        )
    }
}

@Composable
fun Gap(h: Int = 12) { Spacer(Modifier.height(h.dp)) }

@Composable
fun eoFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedTextColor = Eo.Text, unfocusedTextColor = Eo.Text, focusedBorderColor = Eo.On, unfocusedBorderColor = Eo.Border,
    focusedLabelColor = Eo.On, unfocusedLabelColor = Eo.Text2, cursorColor = Eo.On,
)

/** Título de tela: grande, uma linha, com ações opcionais à direita. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Eo.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
        actions()
    }
}

/** Estado vazio ou de erro, sempre com uma frase do que fazer e (se houver) um botão que resolve. */
@Composable
fun EmptyState(icon: ImageVector, title: String, hint: String, modifier: Modifier = Modifier, error: Boolean = false, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = if (error) Eo.Danger else Eo.Text2, modifier = Modifier.size(40.dp))
        Text(title, color = Eo.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(hint, color = Eo.Text2, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(4.dp)); EoButton(action, onAction) }
    }
}

/** Linha de seção dentro de uma lista ("Recebidos · 2"). */
@Composable
fun ListHeader(text: String, color: Color = Eo.Text2) {
    Text(text.uppercase(), color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

/**
 * O único seletor de presença do app: Invisível, Discreto ou Visível. Vale dentro e fora dos lugares.
 * Invisível: ninguém te vê e você só vê pontos. Discreto: fora de um lugar você é um ponto sem foto; dentro, todos do lugar se veem.
 * Visível: foto para quem está perto, dentro e fora.
 */
@Composable
fun PresenceSelector(current: com.esquemaon.core.Presence, modifier: Modifier = Modifier, onPick: (com.esquemaon.core.Presence) -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Eo.Card).border(BorderStroke(1.dp, Eo.Border), RoundedCornerShape(16.dp)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        com.esquemaon.core.Presence.entries.forEach { p ->
            val on = p == current
            val label = stringResource(presenceLabel(p))
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(if (on) presenceColor(p) else Color.Transparent)
                    .clickable(onClickLabel = label) { onPick(p) }.padding(vertical = 8.dp).semantics { selected = on },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(presenceIcon(p), contentDescription = null, tint = if (on) Eo.Bg else Eo.Text2, modifier = Modifier.size(18.dp))
                Text(label, color = if (on) Eo.Bg else Eo.Text, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

fun presenceLabel(p: com.esquemaon.core.Presence) = when (p) {
    com.esquemaon.core.Presence.INVISIVEL -> R.string.presence_invisible
    com.esquemaon.core.Presence.DISCRETO -> R.string.presence_discreet
    com.esquemaon.core.Presence.VISIVEL -> R.string.presence_visible
}
fun presenceHint(p: com.esquemaon.core.Presence) = when (p) {
    com.esquemaon.core.Presence.INVISIVEL -> R.string.presence_invisible_hint
    com.esquemaon.core.Presence.DISCRETO -> R.string.presence_discreet_hint
    com.esquemaon.core.Presence.VISIVEL -> R.string.presence_visible_hint
}
fun presenceColor(p: com.esquemaon.core.Presence) = when (p) {
    com.esquemaon.core.Presence.INVISIVEL -> Eo.Text2
    com.esquemaon.core.Presence.DISCRETO -> Eo.Friend
    com.esquemaon.core.Presence.VISIVEL -> Eo.On
}
fun presenceIcon(p: com.esquemaon.core.Presence): ImageVector = when (p) {
    com.esquemaon.core.Presence.INVISIVEL -> androidx.compose.material.icons.Icons.Outlined.VisibilityOff
    com.esquemaon.core.Presence.DISCRETO -> androidx.compose.material.icons.Icons.Outlined.Lens
    com.esquemaon.core.Presence.VISIVEL -> androidx.compose.material.icons.Icons.Outlined.Visibility
}

/** Pílula pequena de estado ("no lugar", "a caminho"). */
@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, color = Eo.Bg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(color).padding(horizontal = 8.dp, vertical = 2.dp))
}
