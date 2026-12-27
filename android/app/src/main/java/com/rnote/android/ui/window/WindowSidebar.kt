package com.rnote.android.ui.window

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rnote.android.ui.components.RnoteAnchor
import com.rnote.android.ui.components.RnoteIconButton
import com.rnote.android.ui.components.rnoteAnchor
import com.rnote.android.ui.icons.RnoteIcon
import com.rnote.android.ui.motion.RnoteMotion
import com.rnote.android.ui.theme.LocalRnoteColors
import com.rnote.android.ui.theme.LocalRnoteMotion
import com.rnote.android.ui.theme.RnoteDimens
import com.rnote.android.ui.theme.RnoteType

/**
 * The sidebar frame, after `Sidebar.svelte`: its header with the Workspace and
 * Settings switch (and the close button when it lies over the page, or the app
 * menu button when it sits beside it), and the page content below.
 */
@Composable
internal fun WindowSidebar(
    page: SidebarPage,
    narrow: Boolean,
    leftHanded: Boolean,
    appMenuOpen: Boolean,
    onPage: (SidebarPage) -> Unit,
    onClose: () -> Unit,
    onAppMenu: () -> Unit,
    appAnchor: RnoteAnchor,
    modifier: Modifier = Modifier,
    workspace: @Composable () -> Unit,
    settings: @Composable () -> Unit,
) {
    val colors = LocalRnoteColors.current
    val motion = LocalRnoteMotion.current
    val fade = remember { Animatable(1f) }
    // The page is there from the first frame; only a change of the page fades in.
    var shownPage by remember { mutableStateOf(page) }
    LaunchedEffect(page) {
        if (page == shownPage) return@LaunchedEffect
        shownPage = page
        if (motion.enabled) {
            fade.snapTo(0f)
            fade.animateTo(1f, motion.tween(RnoteMotion.FAST_MS, RnoteMotion.Ease))
        } else {
            fade.snapTo(1f)
        }
    }
    Column(
        modifier = modifier
            .keepTouches()
            .fillMaxHeight()
            .background(colors.appBg)
            .testTag("sidebar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(RnoteDimens.headerHeight)
                .background(colors.headerBg)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SidebarTab(text = "Workspace", icon = "workspacebrowser", selected = page == SidebarPage.Workspace, testTag = "sidebar-tab-workspace") { onPage(SidebarPage.Workspace) }
                SidebarTab(text = "Settings", icon = "settings", selected = page == SidebarPage.Settings, testTag = "sidebar-tab-settings") { onPage(SidebarPage.Settings) }
            }
            if (narrow) {
                RnoteIconButton(
                    icon = if (leftHanded) "dir-right" else "dir-left",
                    contentDescription = "Close sidebar",
                    onClick = onClose,
                    iconSize = 18.dp,
                    visualSize = 40.dp,
                    testTag = "sidebar-close",
                )
            } else {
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
        }
        WindowHairline()
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .graphicsLayer { alpha = fade.value }
                .verticalScroll(rememberScrollState()),
        ) {
            if (page == SidebarPage.Workspace) {
                Box(Modifier.fillMaxWidth()) { workspace() }
            } else {
                Box(Modifier.fillMaxWidth()) { settings() }
            }
        }
    }
}

@Composable
private fun SidebarTab(
    text: String,
    icon: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .width(100.dp)
            .height(RnoteDimens.tap)
            .clip(RoundedCornerShape(RnoteDimens.radiusControl))
            .selectable(selected = selected, role = Role.Tab, interactionSource = null, indication = null, onClick = onClick)
            .background(if (selected) colors.selected else androidx.compose.ui.graphics.Color.Transparent)
            .semantics { contentDescription = text }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            RnoteIcon(name = icon, size = 16.dp, tint = colors.text)
            Text(text = text, style = RnoteType.sbTab, color = colors.text, maxLines = 1)
        }
    }
}
