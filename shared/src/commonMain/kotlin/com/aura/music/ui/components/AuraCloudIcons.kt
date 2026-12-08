package com.aura.music.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Lucide cloud family (ISC, see composeResources/files/lucide-license.txt), shared with the approved album preview. */
object AuraCloudIcons {
    val Cloud by lazy { outline("Cloud", "M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z") }
    val CloudDownload by lazy { outline("CloudDownload", "M12 13v8l-4-4", "m12 21 4-4", cloudOpen) }
    val CloudUpload by lazy { outline("CloudUpload", "M12 13v8", cloudOpen, "m8 17 4-4 4 4") }
    val CloudDone by lazy { outline("CloudDone", cloudOpen, "m8 17 3 3 5-6") }
    private const val cloudOpen = "M4.393 15.269A7 7 0 1 1 15.71 8h1.79a4.5 4.5 0 0 1 2.436 8.284"

    private fun outline(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { path -> addPath(addPathNodes(path), fill = null,
                stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
        }.build()
}
