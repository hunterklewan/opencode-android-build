package ai.opencode.infinite.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

@Composable
internal fun AttachmentPopup(touchY: Int, dismiss: () -> Unit, photos: () -> Unit, files: () -> Unit) {
    val margin = with(LocalDensity.current) { 10.dp.roundToPx() }
    val gap = with(LocalDensity.current) { 26.dp.roundToPx() }
    val position = object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
            layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
            val bottom = minOf(windowSize.height, anchorBounds.bottom)
            val tap = if (touchY > 0) minOf(anchorBounds.top + touchY, bottom) else bottom - gap
            val top = (minOf(tap, bottom) - gap - popupContentSize.height)
                .coerceAtLeast(anchorBounds.top + margin)
            return IntOffset(anchorBounds.left + margin, top)
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = dismiss,
        properties = PopupProperties(focusable = true)) {
        Surface(shape = RoundedCornerShape(18.dp), color = Pal.layer2,
            border = BorderStroke(1.dp, Pal.border), shadowElevation = 8.dp) {
            Column(Modifier.width(176.dp).padding(vertical = 4.dp)) {
                DropdownMenuItem(text = { Text("รูปภาพ", color = Pal.text) },
                    leadingIcon = { Icon(Icons.Outlined.Photo, null, tint = Pal.accent) }, onClick = photos)
                HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = Pal.border)
                DropdownMenuItem(text = { Text("ไฟล์", color = Pal.text) },
                    leadingIcon = { Icon(Icons.Outlined.Folder, null, tint = Pal.accent) }, onClick = files)
            }
        }
    }
}
