package com.omnidot.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnidot.ui.theme.Nunito

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = 24.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SurfaceCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    RaisedCard(modifier = modifier.fillMaxWidth(), content = content)
}

@Composable
fun PhonePreview(bitmap: ImageBitmap, modifier: Modifier = Modifier, width: Dp = 112.dp) {
    val ratio = bitmap.width.toFloat() / bitmap.height
    val colors = MaterialTheme.colorScheme
    // Frame details scale with the width (designed at 200dp).
    val k = width.value / 200f
    val frame = RoundedCornerShape((36 * k).dp)
    Box(modifier.width(width)) {
        Box(
            Modifier.fillMaxWidth()
                .background(colors.surface, frame)
                .border(2.dp, colors.outline, frame)
                .padding((8 * k).dp),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape((28 * k).dp))) {
                Image(bitmap, contentDescription = "Lock screen preview", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Text(
                    "10:09",
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = (44 * k).dp),
                    fontFamily = Nunito,
                    fontSize = (32 * k).sp,
                    fontWeight = FontWeight.Light,
                    color = androidx.compose.ui.graphics.Color.White,
                )
            }
            Box(Modifier.align(Alignment.TopCenter).padding(top = (8 * k).dp).size((6 * k).dp).background(colors.outline, CircleShape))
        }
    }
}
