package com.rnote.android.ui.notebooks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.theme.LocalRnoteColors

/**
 * The head of the file list, as on desktop Rnote (`workspacebrowser.ui`) and
 * `WorkspaceHead.svelte`: the folder name centred, the path below it in small dim text
 * shortened at the start, a button to go up and a menu of folder actions.
 */
@Composable
fun WorkspaceHead(
    name: String,
    segments: List<String>,
    canUp: Boolean,
    onUp: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
    /** Points the folder menu at the menu button itself (the web's centre of the button). */
    menuAnchor: RnoteAnchor? = null,
) {
    val colors = LocalRnoteColors.current
    val path = folderPath(segments)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 5.dp)
            .testTag("workspace-head"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = name,
                color = colors.text,
                style = TextStyle(fontSize = 15.2.sp, fontWeight = FontWeight.Bold, lineHeight = 18.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("folder-name"),
            )
            // The path is shortened at the start: the end (the folder you are in) stays.
            Text(
                text = path,
                color = colors.textDim,
                style = TextStyle(fontSize = 12.16.sp, lineHeight = 15.sp),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.StartEllipsis,
                textAlign = TextAlign.Start,
                modifier = Modifier.testTag("folder-path"),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RnoteIconButton(
                icon = "dir-up",
                contentDescription = "Move Directory up",
                onClick = onUp,
                enabled = canUp,
                iconSize = 16.dp,
                visualSize = 32.dp,
                testTag = "folder-up",
            )
            RnoteIconButton(
                icon = "dir-actions",
                contentDescription = "Folder actions",
                onClick = onMenu,
                iconSize = 16.dp,
                visualSize = 32.dp,
                testTag = "folder-menu-toggle",
                modifier = if (menuAnchor != null) Modifier.rnoteAnchor(menuAnchor) else Modifier,
            )
        }
    }
}
