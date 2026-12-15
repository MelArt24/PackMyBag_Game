package com.am24.packmybag.presentation.elements

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.darkBlue
import com.am24.packmybag.ui.theme.middleBlue

internal val gameSurface = Color(0xFF1B1F26)
internal val gameDivider = Color(0xFF303640)
internal val gameShape = RoundedCornerShape(16.dp)

@Composable
internal fun GameTitle(text: String) {
    Text(text, fontFamily = CodaFontFamily, fontSize = 30.sp, lineHeight = 36.sp)
}

@Composable
internal fun GameSection(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontFamily = CodaFontFamily, fontSize = 22.sp, lineHeight = 28.sp)
}

@Composable
internal fun GameValue(label: Int, value: String) {
    Text(stringResource(label), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun GameIcon(icon: Int, accent: Color, modifier: Modifier = Modifier.size(40.dp)) {
    Box(modifier.background(accent.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = accent)
    }
}

@Composable
internal fun GameAction(label: Int, onClick: () -> Unit, enabled: Boolean = true) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    Button(
        onClick = onClick,
        modifier = if (enabled) modifier.clip(gameShape)
            .background(Brush.horizontalGradient(listOf(darkBlue, middleBlue, darkBlue))) else modifier,
        enabled = enabled,
        shape = gameShape,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
    ) {
        Text(stringResource(label), fontFamily = CodaFontFamily)
    }
}
