package com.esquemaon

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
