package com.rnote.android.ui.window

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/**
 * The header bar of the window, after `Header.svelte`: sidebar toggle, new
 * tab, tab overview, focus mode, the centred title with its unsaved dot and
 * file line, save, the canvas menu, the app menu, and the zoom controls (in
 * the canvas menu).
 */
@Composable
internal fun WindowHeader(
    state: RnoteWindowState,
    callbacks: RnoteWindowCallbacks,
    compact: Boolean,
    tiny: Boolean,
    menuInSidebar: Boolean,
    appMenuOpen: Boolean,
    canvasMenuOpen: Boolean,
    canvasAnchor: RnoteAnchor,
    appAnchor: RnoteAnchor,
    onSidebarToggle: () -> Unit,
    onNewTab: () -> Unit,
    onOverview: () -> Unit,
    onFocusMode: () -> Unit,
    onSave: () -> Unit,
    onCanvasMenu: () -> Unit,
    onAppMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalRnoteColors.current
    val sidebar = state.sidebar
    val focus = state.focusMode
    val saveLabel = when {
        !state.canSave -> "Save"
        state.saveState == "saving" -> "Saving…"
        state.saveState == "failed" -> "Save failed"
        else -> "Save"
    }
    val gap = if (compact) 2.dp else 8.dp
    val pad = if (compact) 4.dp else 6.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(RnoteDimens.headerHeight)
            .background(colors.headerBg)
            .padding(horizontal = pad)
            .testTag("headerbar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!state.leftHanded) {
                RnoteIconButton(
                    icon = "sidebar-reveal",
                    contentDescription = "Show/Hide Sidebar",
                    onClick = onSidebarToggle,
                    selected = sidebar,
                    iconSize = 18.dp,
                    visualSize = 40.dp,
                    testTag = "sidebar-toggle",
                )
            }
            RnoteIconButton(
                icon = "tab-new",
                contentDescription = "New tab",
                onClick = onNewTab,
                iconSize = 18.dp,
                visualSize = 40.dp,
                testTag = "new-tab",
            )
            if (!tiny) {
                RnoteIconButton(
                    icon = "ui-overview",
                    contentDescription = "View open tabs",
                    onClick = onOverview,
                    iconSize = 18.dp,
                    visualSize = 40.dp,
                    testTag = "overview-toggle",
                )
            }
            RnoteIconButton(
                icon = "focus-mode",
                contentDescription = if (focus) "Leave focus mode" else "Focus mode",
                onClick = onFocusMode,
                selected = focus,
                iconSize = 18.dp,
                visualSize = 40.dp,
                testTag = "focus-toggle",
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .testTag("title-area"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.dirty) {
                    Text(
                        text = "•",
                        style = RnoteType.docTitle,
                        color = colors.text,
                        modifier = Modifier
                            .testTag("unsaved-dot")
                            .semantics { contentDescription = "Unsaved changes" },
                    )
                }
                Text(
                    text = state.title,
                    style = if (state.dirty) RnoteType.docTitleUnsaved else RnoteType.docTitle,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("doc-title"),
                )
            }
            if (!compact) {
                Text(
                    text = state.subtitle,
                    style = RnoteType.docSub,
                    color = colors.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("doc-sub"),
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            RnoteIconButton(
                icon = "save",
                contentDescription = saveLabel,
                onClick = onSave,
                enabled = state.canSave,
                iconSize = 18.dp,
                visualSize = 40.dp,
                tint = if (state.saveState == "failed") colors.danger else colors.text,
                testTag = "save-button",
            )
            RnoteIconButton(
                icon = "canvasmenu",
                contentDescription = "Canvas menu",
                onClick = onCanvasMenu,
                selected = canvasMenuOpen,
                iconSize = 18.dp,
                visualSize = 40.dp,
                testTag = "canvas-menu-toggle",
                modifier = Modifier.rnoteAnchor(canvasAnchor),
            )
            if (!menuInSidebar) {
                RnoteIconButton(
                    icon = "ui-menu",
                    contentDescription = "Main menu",
                    onClick = onAppMenu,
                    selected = appMenuOpen,
                    iconSize = 18.dp,
                    visualSize = 40.dp,
                    testTag = "app-menu-toggle",
                    modifier = Modifier.rnoteAnchor(appAnchor),
                )
            }
            if (state.leftHanded) {
                RnoteIconButton(
                    icon = "sidebar-reveal",
                    contentDescription = "Show/Hide Sidebar",
                    onClick = onSidebarToggle,
                    selected = sidebar,
                    iconSize = 18.dp,
                    visualSize = 40.dp,
                    testTag = "sidebar-toggle-left",
                )
            }
        }
    }
}

/** A thin line below the header and the tab bar, `.headerbar` border-bottom. */
@Composable
internal fun WindowHairline(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(RnoteDimens.hairline)
            .background(LocalRnoteColors.current.borderSoft),
    )
}
