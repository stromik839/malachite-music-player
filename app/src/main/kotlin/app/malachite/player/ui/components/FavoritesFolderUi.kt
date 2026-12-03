package app.malachite.player.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.malachite.core.i18n.tr
import app.malachite.player.MalachiteApp
import app.malachite.player.data.FavoritesFolder
import app.malachite.player.data.FavoritesTransfer
import app.malachite.player.data.sizeText
import app.malachite.player.ui.LocalNavigator
import app.malachite.player.ui.settings.Hint
import app.malachite.player.ui.settings.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The folder of favourites as a card at the top of the «Избранное» tab: the switch, what the
 * folder is for and how far the copying has got.
 */
@Composable
fun FavoritesFolderCard(modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FavoritesFolderControls(withVisibility = false)
        }
    }
}

/**
 * The switch of the folder of favourites, with what it costs and how far it is; asks before it
 * starts copying (how much room it takes) and when it is switched off (keep the copies or not).
 */
@Composable
fun FavoritesFolderControls(withVisibility: Boolean = true) {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    val s by g.settings.state.collectAsState()
    val st by g.favoritesFolder.status.collectAsState()
    val scope = rememberCoroutineScope()
    var askOn by remember { mutableStateOf(false) }
    var askOff by remember { mutableStateOf(false) }

    // the whole row switches, like every switch of the settings
    Row(
        Modifier.fillMaxWidth().clickable { if (s.favoritesFolder) askOff = true else askOn = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Folder, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(tr("Папка «Избранное» на телефоне"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (!s.favoritesFolder) Text(tr("Выключена"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(s.favoritesFolder, { on -> if (on) askOn = true else askOff = true })
    }
    if (s.favoritesFolder) FavoritesFolderState(st)
    else ExpandableText(
        tr("Копии всех песен с сердечком собираются в отдельную папку главной папки, с именами «Исполнитель - Название»: её можно скинуть на компьютер, флешку, в машину или отправить. Поставили сердечко — песня копируется туда, сняли — копия удаляется, изменилась песня — копия обновляется. Плейлист вручную собирать не нужно. Занимает место: столько же, сколько сами песни."),
    )
    if (s.favoritesFolder && withVisibility) SwitchRow(
        tr("Видна другим плеерам"), s.favoritesFolderVisible,
        tr("Выключено — другие плееры и медиатека Android не видят копии, и избранные песни не показываются там дважды. В файловом менеджере и на компьютере папка видна всегда"),
    ) { v -> g.settings.update { it.copy(favoritesFolderVisible = v) } }

    if (askOn) {
        // what the copies take, and the room there is
        var room by remember { mutableStateOf<Pair<Long, Long>?>(null) }
        LaunchedEffect(Unit) { room = withContext(Dispatchers.IO) { g.favoritesFolder.estimate() } }
        val count = remember { g.library.data.value.let { d -> g.library.tracks.value.count { d.user(it.path).favorite } } }
        AlertDialog(
            onDismissRequest = { askOn = false },
            title = { Text(tr("Собирать избранное в папку?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("В главной папке появится папка «${g.favoritesFolder.folderName()}» с копиями избранных песен: сейчас их ${count}. Копирование идёт в фоне — слушать можно как обычно, а ход виден здесь и в «Процессах»."))
                    room?.let { (need, free) ->
                        Text(tr("Займёт примерно ${sizeText(need)}, свободно на телефоне ${sizeText(free)}."), fontWeight = FontWeight.SemiBold)
                        if (need + 300L * 1024 * 1024 > free) Text(
                            tr("На все копии места не хватит: скопируется сколько поместится, и на телефоне останется запас. Освободите место — папка дополнится сама."),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askOn = false
                    g.settings.update { it.copy(favoritesFolder = true) }
                }) { Text(tr("Включить")) }
            },
            dismissButton = { TextButton(onClick = { askOn = false }) { Text(tr("Отмена")) } },
        )
    }
    if (askOff) AlertDialog(
        onDismissRequest = { askOff = false },
        title = { Text(tr("Выключить папку «Избранное»?")) },
        text = {
            Text(
                if (st.copies > 0) tr("Новые избранные больше не будут туда копироваться. Сделанные копии (${st.copies} песен, ${sizeText(st.bytes)}) можно удалить или оставить. Сами песни в библиотеке не трогаются.")
                else tr("Новые избранные больше не будут туда копироваться. Сами песни в библиотеке не трогаются."),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                askOff = false
                g.settings.update { it.copy(favoritesFolder = false) }
                scope.launch {
                    val n = g.favoritesFolder.removeCopies()
                    nav.toast(tr("Копии удалены: $n. Сами песни на месте"))
                }
            }) { Text(tr("Удалить копии")) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { askOff = false }) { Text(tr("Отмена")) }
                TextButton(onClick = {
                    askOff = false
                    g.settings.update { it.copy(favoritesFolder = false) }
                }) { Text(tr("Оставить копии")) }
            }
        },
    )
}

/** How the folder of favourites is doing: copying (how far), waiting, or how much is in it. */
@Composable
fun FavoritesFolderState(st: FavoritesFolder.Status) {
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        when {
            st.waiting != null -> Text(tr("Скопирует, когда можно будет: ${st.waiting}"), style = small, color = dim)
            st.working -> {
                Text(
                    tr("Копирую ${minOf(st.done + 1, st.total)} из ${st.total}: ${st.now}"),
                    style = small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                LinearProgressIndicator(progress = { if (st.total > 0) st.done.toFloat() / st.total else 0f }, modifier = Modifier.fillMaxWidth())
            }
            st.folder.isNotEmpty() -> Text(tr("В папке ${st.copies} песен • ${sizeText(st.bytes)}"), style = small)
            else -> Text(tr("Готовлю папку…"), style = small, color = dim)
        }
        if (st.folder.isNotEmpty()) Text(st.folder, style = MaterialTheme.typography.labelSmall, color = dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        st.problem?.let { Text(it, style = small, color = MaterialTheme.colorScheme.error) }
    }
}

/**
 * Taking the songs with a heart elsewhere (Settings → «Перенос и резервные копии»): into a folder –
 * a USB stick, the memory card, a folder of the phone – or into one ZIP file.
 */
@Composable
fun FavoritesTransferControls() {
    val g = MalachiteApp.graph
    val nav = LocalNavigator.current
    val s by g.settings.state.collectAsState()
    val folderState by g.favoritesFolder.status.collectAsState()
    val t by g.favoritesTransfer.state.collectAsState()
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    // what goes, and where the songs went last time: looked up off the main thread
    var what by remember { mutableStateOf<Triple<Int, Long, Boolean>?>(null) }
    var last by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    LaunchedEffect(s.favoritesFolder, folderState.copies, t.running) {
        if (t.running) return@LaunchedEffect
        val (w, l) = withContext(Dispatchers.IO) {
            val x = g.favoritesTransfer.what()
            Triple(x.items.size, x.items.sumOf { it.file.length() }, x.fromFolder) to g.favoritesTransfer.lastPlace()
        }
        what = w
        last = l
    }
    val toFolder = rememberLauncherForActivityResult(PickFolder()) { uri -> if (uri != null) g.favoritesTransfer.toFolder(uri) }
    val toZip = rememberLauncherForActivityResult(SaveFile("application/zip")) { uri -> if (uri != null) g.favoritesTransfer.toZip(uri) }

    Hint(tr("Все песни с сердечком одной папкой — на флешку, карту памяти, компьютер, другой телефон или в машину. Имена — «Исполнитель - Название»."))
    what?.let { (n, bytes, fromFolder) ->
        Text(
            when {
                n == 0 -> tr("Песен с сердечком пока нет")
                fromFolder -> tr("Перенесётся папка «${g.favoritesFolder.folderName()}»: $n песен • ${sizeText(bytes)}")
                else -> tr("Перенесутся песни с сердечком прямо из библиотеки: $n • ${sizeText(bytes)}")
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (fromFolder && folderState.working) Text(tr("Папка ещё собирается: перенесётся то, что уже скопировано"), style = small, color = dim)
    }
    if (t.running) FavoritesTransferProgress(t)
    else {
        val any = (what?.first ?: 0) > 0
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // a phone without the system's file picker (some TV boxes) says so instead of closing the player
            Button(enabled = any, onClick = {
                runCatching { toFolder.launch(null) }.onFailure { nav.toast(tr("На этом устройстве нет окна выбора папки")) }
            }) { Text(tr("Скопировать в папку…")) }
            OutlinedButton(enabled = any, onClick = {
                runCatching { toZip.launch(g.favoritesTransfer.targetName() + ".zip") }.onFailure { nav.toast(tr("На этом устройстве нет окна сохранения файла")) }
            }) { Text(tr("Упаковать в ZIP")) }
        }
        last?.let { (uri, name) ->
            OutlinedButton(enabled = any, onClick = { g.favoritesTransfer.toFolder(uri) }) {
                Text(tr("Докопировать в «$name»"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    t.result?.let { Text(it, style = small, color = if (t.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
    Hint(tr("«Скопировать в папку…»: выберите флешку, карту памяти или папку — в ней появится папка «Избранное». Повторно туда же копируются только новые и изменившиеся песни, остальные пропускаются; там ничего не удаляется, и чужие файлы с теми же именами не перезаписываются. «Упаковать в ZIP» — один файл, чтобы отправить в мессенджер, в облако или на компьютер."))
    Hint(tr("Если Android не даёт выбрать саму карту памяти, память телефона или «Загрузки», откройте или создайте папку внутри, например «Music»."))
}

/** How far taking the favourites elsewhere has got, with a way to stop it. */
@Composable
fun FavoritesTransferProgress(t: FavoritesTransfer.State) {
    val g = MalachiteApp.graph
    Text(
        if (t.zip) tr("Упаковываю ${t.done} из ${t.total}: ${t.now}") else tr("Переношу ${minOf(t.done + 1, t.total)} из ${t.total}: ${t.now}"),
        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    LinearProgressIndicator(progress = { if (t.total > 0) t.done.toFloat() / t.total else 0f }, modifier = Modifier.fillMaxWidth())
    OutlinedButton(onClick = { g.favoritesTransfer.stop() }) { Text(tr("Остановить")) }
}

