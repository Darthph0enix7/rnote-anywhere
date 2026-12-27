package com.rnote.android.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rnote.android.ui.components.RnoteButton
import com.rnote.android.ui.components.RnoteButtonKind
import com.rnote.android.ui.components.RnoteDialog
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/** The version the desktop app this is based on shows, `web/src/ui/AboutDialog.svelte`. */
const val RNOTE_VERSION = "0.14.2"

/**
 * The About dialog, after `web/src/ui/AboutDialog.svelte` and desktop's `adw::AboutDialog`:
 * the app icon, name, version and comments, the rows for the website, support, issues and
 * licence, and the pencil sound credit. Links call [onOpenLink] with the URL; hm are opened
 * by the caller (the app opens the browser), so this dialog stays free of Android intents.
 */
@Composable
fun AboutDialog(
    visible: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenLink: (String) -> Unit = {},
) {
    val colors = LocalRnoteColors.current
    RnoteDialog(
        visible = visible,
        onDismiss = onClose,
        title = "About Rnote",
        closeLabel = "Close",
        actions = {
            RnoteButton(text = "Close", onClick = onClose, kind = RnoteButtonKind.Suggested, testTag = "about-close")
        },
        modifier = modifier,
        testTag = "about-dialog",
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    RnoteIcon(name = "brush", size = 38.dp, tint = colors.accentStrong)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Rnote", style = RnoteType.dialogTitle.copy(fontSize = 20.sp), color = colors.text)
                    Text(
                        text = "Version $RNOTE_VERSION (Android)",
                        style = RnoteType.hint.copy(fontSize = 13.44.sp),
                        color = colors.textDim,
                        modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                    )
                    Text(text = "Sketch and take handwritten notes", style = RnoteType.body, color = colors.text)
                    Text(
                        text = "Developed by Felix Zwettler",
                        style = RnoteType.hint.copy(fontSize = 12.8.sp),
                        color = colors.textDim,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(RnoteDimens.radiusCard))
                    .background(colors.cardBg)
                    .border(RnoteDimens.hairline, colors.cardLine, RoundedCornerShape(RnoteDimens.radiusCard)),
            ) {
                LinkRow("Website", "rnote.flxzt.net", "https://rnote.flxzt.net", onOpenLink, first = true)
                LinkRow("Support Questions", "github.com/flxzt/rnote/discussions", "https://github.com/flxzt/rnote/discussions", onOpenLink)
                LinkRow("Report an Issue", "github.com/flxzt/rnote/issues", "https://github.com/flxzt/rnote/issues", onOpenLink)
                DialogRow(title = "License", subtitle = "GNU General Public License, version 3 or later")
            }
            Text(
                text = "Pen sound: \"Pencil, Writing, Close, A\" by InspectorJ, licensed under CC BY 3.0, changed to mono.",
                style = RnoteType.hint.copy(fontSize = 12.48.sp),
                color = colors.textDim,
            )
        }
    }
}

@Composable
private fun LinkRow(
    title: String,
    link: String,
    url: String,
    onOpenLink: (String) -> Unit,
    first: Boolean = false,
) {
    val colors = LocalRnoteColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!first) DialogRowSeparator()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(text = title, style = RnoteType.rowTitle, color = colors.text)
                Text(
                    text = link,
                    style = RnoteType.rowSubtitle,
                    color = colors.accentStrong,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onOpenLink(url) }
                        .testTag("about-link-${url.substringAfter("//").substringBefore("/")}"),
                )
            }
        }
    }
}
