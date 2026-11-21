package com.belowdict.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.ScreenSearchDesktop
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.belowdict.app.App
import com.belowdict.app.Tab
import com.belowdict.app.overlay.OverlayService

@Composable
fun AppRoot(inOverlay: Boolean, onEnterOverlay: () -> Unit = {}) {
    BelowDictTheme {
        val c = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize().background(c.background).then(if (inOverlay) Modifier.border(2.dp, c.secondary) else Modifier).imePadding()) {
            val progress = App.installProgress
            when {
                App.startupError != null -> Text("⚠ " + App.startupError, Modifier.padding(24.dp), color = c.error)
                App.dict == null -> InstallScreen(progress)
                else -> MainLayout(inOverlay, onEnterOverlay)
            }
            App.toast?.let { t ->
                Surface(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 56.dp),
                    color = c.surfaceVariant, shape = RoundedCornerShape(20.dp), shadowElevation = 6.dp
                ) { Text(t, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = c.onSurface) }
            }
        }
    }
}

@Composable
private fun InstallScreen(progress: Float?) {
    val s = LocalStrings.current
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("下部辞書２．０", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(16.dp))
        Text(s.installing, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(8.dp))
        if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(0.7f))
        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.7f))
        Spacer(Modifier.height(8.dp))
        Text(s.installingDesc, fontSize = 12.sp, color = currentExtra.dim, textAlign = TextAlign.Center)
    }
}

private data class TabDef(val tab: Tab, val icon: ImageVector)

private val TABS = listOf(
    TabDef(Tab.DICT, Icons.Filled.MenuBook),
    TabDef(Tab.KANJI, Icons.Filled.Draw),
    TabDef(Tab.READER, Icons.Filled.ScreenSearchDesktop),
    TabDef(Tab.TRANSLATE, Icons.Filled.Translate),
    TabDef(Tab.HISTORY, Icons.Filled.History),
    TabDef(Tab.AI, Icons.Filled.AutoAwesome),
    TabDef(Tab.SETTINGS, Icons.Filled.Settings),
)

@Composable
private fun tabLabel(t: Tab): String {
    val s = LocalStrings.current
    return when (t) {
        Tab.DICT -> s.tabDict; Tab.KANJI -> s.tabKanji; Tab.READER -> s.tabReader; Tab.TRANSLATE -> s.tabTranslate
        Tab.HISTORY -> s.tabHistory; Tab.AI -> s.tabAi; Tab.SETTINGS -> s.tabSettings
    }
}

@Composable
private fun MainLayout(inOverlay: Boolean, onEnterOverlay: () -> Unit) {
    val settings = App.settings
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            // ---------------- side panel (always on the left)
            Column(Modifier.width(settings.sidebarWidth.dp).fillMaxHeight()) {
                for (def in TABS) {
                    val selected = App.tab == def.tab
                    val c = MaterialTheme.colorScheme
                    Box(
                        Modifier.weight(1f).fillMaxWidth()
                            .background(if (selected) currentExtra.selected else c.surface)
                            .border(if (selected) 2.dp else 0.5.dp, if (selected) c.secondary else currentExtra.border)
                            .clickable { App.tab = def.tab },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (settings.compactSidebar) Icon(def.icon, tabLabel(def.tab), tint = if (selected) Color.White else c.onSurface, modifier = Modifier.size(22.dp))
                            if (!settings.compactSidebar || settings.sidebarWidth >= 72) Text(
                                tabLabel(def.tab), fontSize = if (settings.compactSidebar) 11.sp else 17.sp, maxLines = 1,
                                color = if (selected) Color.White else c.onSurface, textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            // ---------------- search bar + content
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 6.dp, end = 6.dp, top = 6.dp)) {
                SearchBar()
                Spacer(Modifier.height(4.dp))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (App.tab) {
                        Tab.DICT -> DictionaryScreen()
                        Tab.KANJI -> KanjiScreen()
                        Tab.READER -> ReaderScreen()
                        Tab.TRANSLATE -> TranslateScreen()
                        Tab.HISTORY -> HistoryScreen()
                        Tab.AI -> AiScreen()
                        Tab.SETTINGS -> SettingsScreen()
                    }
                }
            }
        }
        // ---------------- overlay controls, bottom right
        Row(Modifier.align(Alignment.BottomEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (inOverlay) {
                RoundIcon(Icons.Filled.Close, LocalStrings.current.closeOverlay) { OverlayService.instance?.stopSelf() }
                RoundIcon(Icons.Filled.SwapVert, LocalStrings.current.swapScreen) { OverlayService.instance?.swapScreen() }
                RoundIcon(Icons.Filled.OpenInFull, LocalStrings.current.openApp) { OverlayService.instance?.openApp() }
                RoundIcon(Icons.Filled.UnfoldLess, LocalStrings.current.minimize, highlight = true) { OverlayService.instance?.collapse() }
            } else if (settings.showOverlayButton) {
                RoundIcon(Icons.Filled.PictureInPictureAlt, LocalStrings.current.overlay, highlight = true) { onEnterOverlay() }
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, desc: String, highlight: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(if (highlight) currentExtra.selected else c.surfaceVariant)
            .border(1.5.dp, if (highlight) c.secondary else currentExtra.border, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = if (highlight) Color.White else c.onSurface, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun SearchBar() {
    val s = LocalStrings.current
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(c.surface)
                .border(1.dp, currentExtra.border, RoundedCornerShape(4.dp)).padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (App.query.text.isEmpty()) Text(s.searchHint, color = currentExtra.dim, fontSize = 17.sp, maxLines = 1)
            BasicTextField(
                value = App.query,
                onValueChange = { App.onQueryChanged(it) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 19.sp, color = c.onSurface),
                cursorBrush = SolidColor(c.secondary),
                keyboardOptions = KeyboardOptions(imeAction = if (App.tab == Tab.TRANSLATE || App.tab == Tab.AI) ImeAction.Send else ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { App.submit() }, onSend = { App.submit() }, onDone = { App.submit() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.width(4.dp))
        BoxButton(s.search, Modifier.fillMaxHeight().width(46.dp), fontSize = 19.sp) { App.submit() }
        Spacer(Modifier.width(4.dp))
        BoxButton(s.clear, Modifier.fillMaxHeight().width(40.dp), fontSize = 17.sp) { App.clearQuery() }
    }
}
