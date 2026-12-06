package com.aura.music.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.BlazeOrange

@Composable
internal fun DiscoveryIndicator() {
    Canvas(Modifier.size(20.dp).semantics { contentDescription = "Découverte AURA" }) {
        fun sparkle(x: Float, y: Float, r: Float) {
            val path = Path().apply {
                moveTo(x, y-r)
                quadraticBezierTo(x+r*.16f,y-r*.16f,x+r,y)
                quadraticBezierTo(x+r*.16f,y+r*.16f,x,y+r)
                quadraticBezierTo(x-r*.16f,y+r*.16f,x-r,y)
                quadraticBezierTo(x-r*.16f,y-r*.16f,x,y-r)
                close()
            }
            drawPath(path, BlazeOrange)
        }
        sparkle(size.width*.37f, size.height*.58f, size.width*.32f)
        sparkle(size.width*.79f, size.height*.23f, size.width*.17f)
    }
}
