package com.mb.contact.app.ui

import com.mb.contact.app.data.ContactDetailsRepository
import androidx.compose.foundation.shape.CircleShape
import com.mb.contact.app.str
import com.mb.contact.app.R
import android.provider.ContactsContract
import android.content.ContentUris
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.core.VisibilityThreshold
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.tween
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.isActive
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mb.contact.app.MainViewModel
import com.mb.contact.app.data.AppSettings
import com.mb.contact.app.data.Contact
import com.mb.contact.app.data.ContactDetails
import com.mb.contact.app.data.ContactEditing
import com.mb.contact.app.data.ContactPhoto
import com.mb.contact.app.data.ContactRingtone
import com.mb.contact.app.data.ContactEntry
import com.mb.contact.app.data.DetailItem
import com.mb.contact.app.data.FavHeader
import com.mb.contact.app.data.LetterEntry
import com.mb.contact.app.data.ListEntry
import com.mb.contact.app.data.ListModel
import com.mb.contact.app.data.filterContacts
import com.mb.contact.app.data.PhoneNumber
import com.mb.contact.app.data.normalizePhone
import com.mb.contact.app.data.WaKind
import com.mb.contact.app.data.WhatsAppEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CONTACTS_PERMISSION = Manifest.permission.READ_CONTACTS

private fun isGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

// ---------------------------------------------------------------------------------------------
// Kişiler sekmesi
// ---------------------------------------------------------------------------------------------

@Composable
fun ContactsTab(
    vm: MainViewModel,
    settings: AppSettings,
    directCall: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenManage: () -> Unit,
    openSearch: Boolean = false,
    onOpenSearchConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as ComponentActivity

    var hasPermission by remember { mutableStateOf(isGranted(context, CONTACTS_PERMISSION)) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedLookup by rememberSaveable { mutableStateOf<String?>(null) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // Tuş takımındaki büyüteçten gelindiyse arama kutusu doğrudan açılır (tek seferlik istek).
    LaunchedEffect(openSearch) {
        if (openSearch) {
            query = ""
            searchActive = true
            onOpenSearchConsumed()
        }
    }
    var favEditMode by rememberSaveable { mutableStateOf(false) }
    // Uzun basılan kişi (seçenek penceresi) ve silme onayı bekleyen kişi.
    var favConfirmId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleteConfirmId by rememberSaveable { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        hasPermission = ok
        vm.permissionAsked = true
        if (ok) {
            vm.permanentlyDenied = false
            vm.loadContacts()
        } else {
            vm.permanentlyDenied =
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, CONTACTS_PERMISSION)
        }
    }

    // Uygulamaya her dönüşte (izin ayarlarından, rehber düzenlemeden vb.) izni kontrol et ve rehberi yenile.
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = isGranted(context, CONTACTS_PERMISSION)
                hasPermission = granted
                // Önbellek varsa yeniden okunmaz; rehber değişirse ViewModel gözlemcisi yeniler.
                if (granted) vm.ensureContacts()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = searchActive) {
        searchActive = false
        query = ""
    }
    BackHandler(enabled = favEditMode && !searchActive) {
        favEditMode = false
    }

    // Detay sayfasındaki kişi, rehber yenilendikçe güncel kayıttan çözülür.
    val contacts = vm.contacts
    // Kimlik (CONTACT_ID) yeniden birleşme sonrası değişebilir; kalıcı LOOKUP_KEY ile de eşleştirilir.
    val selected: Contact? = remember(contacts, selectedId, selectedKey, selectedLookup) {
        val id = selectedId
        if (id == null) null
        else contacts.firstOrNull { it.key == selectedKey }
            ?: contacts.firstOrNull { it.id == id }
            ?: selectedLookup?.let { lk -> contacts.firstOrNull { it.lookupKey == lk } }
    }
    LaunchedEffect(selected, vm.contactsLoaded) {
        if (selected != null) {
            selectedKey = selected.key
            selectedId = selected.id
            selectedLookup = selected.lookupKey
        } else if (selectedId != null && vm.contactsLoaded) {
            selectedId = null
            selectedKey = null
            selectedLookup = null
        }
    }

    // Görünen favori sayısı (rehberden silinmiş kayıtlar sayılmaz).
    val favoriteIds = vm.favoriteIds
    val visibleFavoriteCount = remember(contacts, favoriteIds) {
        val ids = contacts.map { it.id }.toHashSet()
        favoriteIds.count { it in ids }
    }
    LaunchedEffect(visibleFavoriteCount, vm.contactsLoaded) {
        if (vm.contactsLoaded && visibleFavoriteCount == 0) favEditMode = false
    }

    // Uzun basma: doğrudan değiştirmez; yalnızca hedef kişiyi tutar ve onay diyaloğunu açar.
    val onToggleFavorite: (Contact) -> Unit = { c ->
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        favConfirmId = c.id
    }
    val favConfirmContact: Contact? = remember(contacts, favConfirmId) {
        val id = favConfirmId
        if (id == null) null else contacts.firstOrNull { it.id == id }
    }

    fun deleteContact(c: Contact) {
        scope.launch {
            // Yalnızca düzenlenebilir (WhatsApp'a ait olmayan) ham kişiler silinir; WhatsApp kayıtlarına dokunulmaz.
            val result = ContactEditing.deleteContact(context.applicationContext, c.id, c.lookupKey)
            val ok = result == ContactEditing.DeleteResult.Deleted
            if (ok) {
                if (c.id in vm.favoriteIds) vm.toggleFavorite(c.id)
                vm.loadContacts()
            }
            Toast.makeText(
                context,
                when (result) {
                    ContactEditing.DeleteResult.Deleted -> str(R.string.x_deleted, c.name)
                    ContactEditing.DeleteResult.WhatsAppOnly ->
                        str(R.string.this_contact_only_has_a_3)
                    ContactEditing.DeleteResult.Failed -> str(R.string.couldn_t_delete_the_contact)
                },
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    val deletePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val target = vm.contacts.firstOrNull { it.id == deleteConfirmId }
        deleteConfirmId = null
        if (!granted) {
            Toast.makeText(context, str(R.string.contacts_write_permission_denied_contact_2), Toast.LENGTH_SHORT).show()
        } else if (target != null) {
            deleteContact(target)
        }
    }

    fun startFavoriteSorting() {
        if (visibleFavoriteCount == 0) {
            Toast.makeText(
                context,
                str(R.string.no_favourites_long_press_a),
                Toast.LENGTH_LONG
            ).show()
        } else {
            searchActive = false
            query = ""
            favEditMode = true
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Liste tam ekran; üst ikon şeridi onun üstünde yüzer (liste şeridin altından kayar).
        Box(Modifier.fillMaxSize()) {
            if (!hasPermission) {
                PermissionPrompt(
                    title = str(R.string.contacts_permission_needed),
                    message = when {
                        vm.permanentlyDenied ->
                            str(R.string.permission_is_off_to_see_2) +
                                str(R.string.allow_contacts)
                        vm.permissionAsked ->
                            str(R.string.i_need_contacts_permission_to)
                        else ->
                            str(R.string.allow_access_to_your_contacts) +
                                str(R.string.your_data_never_leaves_the_2)
                    },
                    buttonText = when {
                        vm.permanentlyDenied -> str(R.string.open_settings)
                        vm.permissionAsked -> str(R.string.request_permission_again)
                        else -> str(R.string.allow)
                    },
                    onClick = {
                        if (vm.permanentlyDenied) {
                            context.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                            )
                        } else {
                            launcher.launch(CONTACTS_PERMISSION)
                        }
                    }
                )
            } else {
                ContactsList(
                    contacts = contacts,
                    model = vm.contactsModel,
                    loaded = vm.contactsLoaded,
                    query = query,
                    settings = settings,
                    favoriteIds = favoriteIds,
                    favEditMode = favEditMode,
                    onCall = { if (it.digits.isNotEmpty()) directCall(it.digits) },
                    onSelect = {
                        selectedId = it.id
                        selectedKey = it.key
                        selectedLookup = it.lookupKey
                    },
                    onToggleFavorite = onToggleFavorite,
                    onStartFavEdit = { startFavoriteSorting() },
                    onDoneFavEdit = { favEditMode = false },
                    onResetFavorites = {
                        vm.resetFavoritesAlphabetical()
                        Toast.makeText(context, str(R.string.favorites_sorted_a_z), Toast.LENGTH_SHORT).show()
                    },
                    onReorderFavorites = { ids -> vm.reorderFavorites(ids) }
                )
            }
        }

        TopScrim(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            TopActionRow(
                searchActive = searchActive,
                query = query,
                searchSp = settings.searchSp,
                canSearch = hasPermission,
                onQueryChange = { query = it },
                onSearchOpen = { searchActive = true },
                onSearchClose = {
                    searchActive = false
                    query = ""
                },
                onSortFavorites = { startFavoriteSorting() },
                onOpenSettings = onOpenSettings,
                onOpenManage = onOpenManage
            )
        }
    }

    // Uzun basma penceresi: favori ve silme (tek, ekran seviyesinde).
    favConfirmContact?.let { c ->
        val isFav = c.id in favoriteIds
        val dismissConfirm = { favConfirmId = null }
        // Kompakt, yuvarlak köşeli kart: üstte kişi adı, ince ayırıcı, altında ikonlu iki satır.
        // Menü dışına dokunulunca (veya geri tuşuyla) kapanır; "İptal" düğmesi yoktur.
        Dialog(
            onDismissRequest = dismissConfirm,
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
                usePlatformDefaultWidth = false
            )
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                    Text(
                        text = c.name,
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    LongPressMenuRow(
                        icon = if (isFav) Icons.Rounded.Star else AppIcons.StarOutline,
                        iconTint = MaterialTheme.colorScheme.primary,
                        label = if (isFav) str(R.string.remove_from_favorites) else str(R.string.add_to_favorites),
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            val nowFavorite = vm.toggleFavorite(c.id)
                            Toast.makeText(
                                context,
                                if (nowFavorite) str(R.string.x_added_to_favorites, c.name)
                                else str(R.string.x_removed_from_favorites, c.name),
                                Toast.LENGTH_SHORT
                            ).show()
                            dismissConfirm()
                        }
                    )
                    LongPressMenuRow(
                        icon = AppIcons.TrashOutline,
                        iconTint = MaterialTheme.colorScheme.error,
                        label = str(R.string.delete),
                        labelColor = MaterialTheme.colorScheme.error,
                        onClick = {
                            deleteConfirmId = c.id
                            dismissConfirm()
                        }
                    )
                }
            }
        }
    }

    contacts.firstOrNull { it.id == deleteConfirmId }?.let { c ->
        AlertDialog(
            onDismissRequest = { deleteConfirmId = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(str(R.string.delete_contact)) },
            text = { Text(str(R.string.x_will_be_deleted_from, c.name)) },
            confirmButton = {
                TextButton(onClick = {
                    if (isGranted(context, android.Manifest.permission.WRITE_CONTACTS)) {
                        deleteConfirmId = null
                        deleteContact(c)
                    } else {
                        deletePermission.launch(android.Manifest.permission.WRITE_CONTACTS)
                    }
                }) { Text(str(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmId = null }) { Text(str(R.string.cancel_2)) }
            }
        )
    }

    selected?.let { c ->
        ContactDetailSheet(
            contact = c,
            vm = vm,
            settings = settings,
            onCall = directCall,
            onDismiss = {
                selectedId = null
                selectedKey = null
                selectedLookup = null
            }
        )
    }
}

/** Uzun basma kartındaki sola hizalı ikon + metin satırı. */
@Composable
private fun LongPressMenuRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    labelColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(28.dp)
        )
        Spacer(Modifier.width(16.dp))
        Text(text = label, color = labelColor, fontSize = 20.sp)
    }
}

/** Sağ üstte arama ve üç nokta menüsü; arama açıkken arama kutusu. */
@Composable
private fun TopActionRow(
    searchActive: Boolean,
    query: String,
    searchSp: Int,
    canSearch: Boolean,
    onQueryChange: (String) -> Unit,
    onSearchOpen: () -> Unit,
    onSearchClose: () -> Unit,
    onSortFavorites: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenManage: () -> Unit
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var menuOpen by remember { mutableStateOf(false) }

    if (searchActive) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = TopBarHeight)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactSearchField(
                value = query,
                onValueChange = onQueryChange,
                textSp = searchSp,
                placeholder = str(R.string.search_name_or_number),
                modifier = Modifier.weight(1f),
                focusRequester = focus,
                onSearch = { keyboard?.hide() }
            )
            IconButton(onClick = onSearchClose) {
                Icon(Icons.Rounded.Close, contentDescription = str(R.string.clear_and_close_search))
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = TopBarHeight)
                .padding(end = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Yeni kişi: eski mavi + FAB'ın yerine, referanstaki gibi üst sağda.
            IconButton(onClick = { ContactEditorState.openNew() }) {
                Icon(Icons.Rounded.Add, contentDescription = str(R.string.add_new_contact))
            }
            IconButton(onClick = onSearchOpen, enabled = canSearch) {
                Icon(Icons.Rounded.Search, contentDescription = str(R.string.search))
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = str(R.string.more_options))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(str(R.string.sort_favorites), fontSize = 16.sp) },
                        onClick = {
                            menuOpen = false
                            onSortFavorites()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(str(R.string.block_and_filter), fontSize = 16.sp) },
                        onClick = {
                            menuOpen = false
                            openBlockedNumbers(context)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(str(R.string.manage_contacts), fontSize = 16.sp) },
                        onClick = {
                            menuOpen = false
                            onOpenManage()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(str(R.string.settings), fontSize = 16.sp) },
                        onClick = {
                            menuOpen = false
                            onOpenSettings()
                        }
                    )
                }
            }
        }
    }
}

private fun entryContentType(entry: ListEntry): Int = when (entry) {
    FavHeader -> 0
    is LetterEntry -> 1
    is ContactEntry -> 2
}

/** Arama sonucu: hangi sorgu için üretildiği ve hazır satırlar (arka planda hesaplanır). */
private class SearchResult(val query: String, val entries: List<ListEntry>)

@Composable
private fun ContactsList(
    contacts: List<Contact>,
    model: ListModel,
    loaded: Boolean,
    query: String,
    settings: AppSettings,
    favoriteIds: List<Long>,
    favEditMode: Boolean,
    onCall: (Contact) -> Unit,
    onSelect: (Contact) -> Unit,
    onToggleFavorite: (Contact) -> Unit,
    onStartFavEdit: () -> Unit,
    onDoneFavEdit: () -> Unit,
    onResetFavorites: () -> Unit,
    onReorderFavorites: (List<Long>) -> Unit
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val trimmed = query.trim()
    val searching = trimmed.isNotEmpty()

    val favSet = remember(favoriteIds) { favoriteIds.toHashSet() }

    // Sıralama modu açılınca favori bölümünün görünmesi için listenin başına git.
    LaunchedEffect(favEditMode) {
        if (favEditMode) listState.animateScrollToItem(0)
    }

    // Arama kutusundaki metin anında güncellenir; filtreleme kısa debounce ile Default dispatcher'da
    // yapılır ve yeni tuş gelince eskisi iptal edilir. Sonuç gelene dek önceki liste ekranda kalır.
    var result by remember { mutableStateOf(SearchResult("", emptyList())) }
    LaunchedEffect(contacts, trimmed) {
        if (trimmed.isEmpty()) {
            result = SearchResult("", emptyList())
        } else {
            delay(60)
            val entries = withContext(Dispatchers.Default) {
                filterContacts(contacts, trimmed).map { ContactEntry(it, "s_") }
            }
            result = SearchResult(trimmed, entries)
        }
    }
    val resultReady = result.query == trimmed

    // ---- Favori sürükle-bırak ----
    val drag = remember { FavDragState() }
    val density = LocalDensity.current
    val editEntries = remember(model) {
        model.entries.filter { it is FavHeader || (it is ContactEntry && it.favIndex >= 0) }
    }

    // Sürüklenen satır, merkezi başka bir favori satırının üstüne gelince sıra yer değiştirir.
    fun checkSwap() {
        val key = drag.activeKey ?: return
        if (drag.settling) return
        val list = drag.order ?: return
        val from = list.indexOfFirst { it.key == key }
        if (from < 0) return
        val infos = listState.layoutInfo.visibleItemsInfo
        val me = infos.firstOrNull { it.key == key } ?: return
        if (me.index != from) return // yerleşim henüz yeni sıraya güncellenmedi
        val center = me.offset + me.size / 2f + drag.offset
        val target = infos.firstOrNull {
            it.key != key && (it.key as? String)?.startsWith("f_") == true &&
                center >= it.offset && center <= it.offset + it.size
        } ?: return
        val to = target.index
        if (to == from) return
        val moved = list.toMutableList()
        moved.add(to, moved.removeAt(from))
        drag.order = moved
        // Satır yeni yuvasına geçti: parmakla aynı hizada kalması için ofseti telafi et.
        val newOffset = if (to > from) target.offset + target.size - me.size else target.offset
        drag.offset += (me.offset - newOffset).toFloat()
    }

    fun startDrag(key: String, current: List<ListEntry>) {
        if (drag.activeKey != null) return
        drag.order = current
        drag.offset = 0f
        drag.settling = false
        drag.activeKey = key
    }

    fun dragBy(dy: Float) {
        if (drag.activeKey == null || drag.settling) return
        drag.offset += dy
        checkSwap()
    }

    fun endDrag(commit: Boolean) {
        if (drag.activeKey == null || drag.settling) return
        drag.settling = true
        if (commit) {
            val ids = drag.order.orEmpty()
                .filterIsInstance<ContactEntry>()
                .filter { it.key.startsWith("f_") }
                .map { it.contact.id }
            onReorderFavorites(ids)
        } else {
            drag.order = null
        }
        scope.launch {
            val anim = Animatable(drag.offset)
            anim.animateTo(0f, tween(150)) { drag.offset = value }
            drag.activeKey = null
            drag.settling = false
        }
    }

    // Bırakınca sıralama modeline yansıyana kadar çalışma sırası ekranda kalır (titreme olmaz).
    LaunchedEffect(model, drag.activeKey) {
        if (drag.activeKey != null) return@LaunchedEffect
        val o = drag.order ?: return@LaunchedEffect
        fun favKeys(l: List<ListEntry>) = l.filter { it.key.startsWith("f_") }.map { it.key }
        if (favKeys(o) != favKeys(editEntries)) delay(500)
        drag.order = null
    }
    LaunchedEffect(favEditMode) { if (!favEditMode) drag.order = null }

    // Sürüklerken liste kenarına yaklaşınca kendiliğinden kayar.
    LaunchedEffect(drag.activeKey) {
        val key = drag.activeKey ?: return@LaunchedEffect
        val edge = with(density) { 72.dp.toPx() }
        val step = with(density) { 10.dp.toPx() }
        while (isActive) {
            withFrameNanos { }
            if (drag.settling) continue
            val info = listState.layoutInfo
            val me = info.visibleItemsInfo.firstOrNull { it.key == key } ?: continue
            val top = me.offset + drag.offset
            val bottom = top + me.size
            val delta = when {
                top < info.viewportStartOffset + edge -> -step
                bottom > info.viewportEndOffset - info.afterContentPadding - edge -> step
                else -> 0f
            }
            if (delta != 0f) {
                val consumed = listState.scrollBy(delta)
                if (consumed != 0f) {
                    drag.offset += consumed
                    checkSwap()
                }
            }
        }
    }

    // Harf şeridi geri çağrısı: model/listState değişmedikçe aynı lambda (şerit gereksiz yeniden çizilmez).
    val onPickLetter: (String) -> Unit = remember(model, listState) {
        { letter ->
            val index = model.letterIndex[letter]
            if (index != null) {
                scope.launch { listState.scrollToItem(index) }
            }
        }
    }

    when {
        !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        contacts.isEmpty() -> EmptyMessage(str(R.string.no_saved_contacts_found))
        searching && resultReady && result.entries.isEmpty() -> EmptyMessage(str(R.string.no_results))
        else -> {
            // İlk sonuç hesaplanana dek (birkaç ms) boş liste yerine mevcut liste görünür kalır.
            val showResults = searching && (resultReady || result.query.isNotEmpty())
            val editing = favEditMode && !searching
            val entries: List<ListEntry> = when {
                showResults -> result.entries
                // Sıralama modunda yalnızca favoriler gösterilir; sürüklerken çalışma sırası kullanılır.
                editing -> drag.order ?: editEntries
                else -> model.entries
            }
            val showStrip = !searching && !favEditMode && model.letters.size > 1
            val endPad = if (showStrip) 32.dp else 12.dp

            Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    // Alt boşluk: yüzen kapsül alt çubuk son satırı kapatmasın.
                    contentPadding = PaddingValues(
                        top = topBarInset(),
                        bottom = LocalBottomBarInset.current + 8.dp
                    )
                ) {
                    items(
                        entries,
                        key = { it.key },
                        // Aynı türdeki satırlar birbirinin düzenini yeniden kullanır → daha akıcı kaydırma.
                        contentType = { entryContentType(it) }
                    ) { entry ->
                        when (entry) {
                            FavHeader -> FavoritesHeader(
                                count = model.favoriteCount,
                                editMode = favEditMode,
                                endPad = endPad,
                                onStartEdit = onStartFavEdit,
                                onDone = onDoneFavEdit,
                                onResetAlphabetical = onResetFavorites
                            )
                            is LetterEntry -> LetterBand(entry.letter)
                            is ContactEntry ->
                                if (favEditMode && !searching && entry.favIndex >= 0) {
                                    val rowKey = entry.key
                                    val isDragged = drag.activeKey == rowKey
                                    FavoriteReorderRow(
                                        contact = entry.contact,
                                        nameSp = settings.nameSp,
                                        dragging = isDragged,
                                        dragOffset = { drag.offset },
                                        onDragStart = { startDrag(rowKey, entries) },
                                        onDrag = { dy -> dragBy(dy) },
                                        onDragEnd = { endDrag(commit = true) },
                                        onDragCancel = { endDrag(commit = true) },
                                        // Sürüklenen satır kendi ofsetini kullanır (yerleşim animasyonu yok); diğerleri yumuşakça kayar.
                                        modifier = Modifier.animateItem(
                                            placementSpec = if (isDragged) null else spring(
                                                stiffness = Spring.StiffnessMediumLow,
                                                visibilityThreshold = IntOffset.VisibilityThreshold
                                            )
                                        )
                                    )
                                } else {
                                    ContactRow(
                                        contact = entry.contact,
                                        settings = settings,
                                        endPad = endPad,
                                        isFavorite = entry.contact.id in favSet,
                                        onClick = { onSelect(entry.contact) },
                                        onLongClick = { onToggleFavorite(entry.contact) },
                                        onCall = { onCall(entry.contact) }
                                    )
                                }
                        }
                    }
                }

                if (showStrip) {
                    AlphabetStrip(
                        letters = model.letters,
                        onPick = onPickLetter,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = topBarInset() + 8.dp, bottom = LocalBottomBarInset.current)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyMessage(text: String) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactRow(
    contact: Contact,
    settings: AppSettings,
    endPad: Dp,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCall: () -> Unit
) {
    val nameSp = settings.nameSp
    val phoneSp = settings.phoneSp
    // Yalnızca satır boşlukları ve avatar yazı boyutuyla ölçeklenir; arama ikonu sabit/standart boyuttadır.
    // Büyük puntolarda ilk satırın üstü kırpılmasın diye dikey boşluk cömert tutulur.
    val vPad = remember(nameSp) { maxOf(10f, nameSp * 0.42f).dp }
    val avatarSize = remember(nameSp) { (nameSp * 1.5f).coerceIn(44f, 52f).dp }
    val gap = remember(nameSp, phoneSp) { (maxOf(nameSp, phoneSp) * 0.08f).dp }
    // Kompakt liste: satırlar arasında avatarın sağından başlayan ince ayırıcı çizgi (tek draw çağrısı).
    val dividerColor = MaterialTheme.colorScheme.outlineVariant
    val showPhoto = settings.showPhoto
    val dividerStart = if (showPhoto) 16.dp + avatarSize + 16.dp else 16.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val y = size.height - 0.5.dp.toPx()
                drawLine(
                    color = dividerColor,
                    start = Offset(dividerStart.toPx(), y),
                    end = Offset(size.width - endPad.toPx(), y),
                    strokeWidth = 1.dp.toPx()
                )
            }
            // Tek dokunma: kişi kartı. Uzun basma: favori / sil seçenekleri.
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = str(R.string.options)
            )
            .heightIn(min = 60.dp)
            .padding(start = 16.dp, end = endPad, top = vPad, bottom = vPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // "Kişinin profil resmini göster" kapalıysa avatar hiç çizilmez (satır sola yaslanır).
        if (showPhoto) {
            Avatar(name = contact.name, photoUri = contact.photoUri, size = avatarSize)
            Spacer(Modifier.width(16.dp))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            // Favoriler zaten üstte ayrı bölümde: satırda yıldız ikonu gösterilmez.
            Text(
                text = contact.name,
                fontSize = nameSp.sp,
                lineHeight = (nameSp * 1.4f).sp,
                fontWeight = FontWeight.Medium,
                // Uzun isimler kırpılmadan alt satıra sarar.
                color = MaterialTheme.colorScheme.onBackground
            )
            if (settings.showNumberInList && !contact.hasPhone) {
                Spacer(Modifier.height(gap))
                Text(
                    text = str(R.string.no_phone_number),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (settings.showNumberInList) {
                Spacer(Modifier.height(gap))
                // Satırda ilk/varsayılan numara gösterilir.
                Text(
                    text = contact.number,
                    fontSize = phoneSp.sp,
                    lineHeight = (phoneSp * 1.4f).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (contact.organizationLine.isNotEmpty()) {
                Text(
                    text = contact.organizationLine,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (settings.showCallIcon && contact.hasPhone) {
            // Yuvarlak arkaplansız, sade yeşil telefon ikonu: doğrudan arama başlatır.
            IconButton(
                onClick = onCall,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    Icons.Rounded.Call,
                    contentDescription = str(R.string.call_x, contact.name),
                    tint = callGreen(settings.darkTheme),
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Favoriler bölümü: başlık ve sıralama modu satırı
// ---------------------------------------------------------------------------------------------


/** Alfabetik grup başlığı: satır genişliğinde koyu bant içinde harf (avatarlarla karışmaz). */
@Composable
private fun LetterBand(letter: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .heightIn(min = 44.dp)
            .padding(start = 32.dp, top = 8.dp, bottom = 8.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = letter,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun FavoritesHeader(
    count: Int,
    editMode: Boolean,
    endPad: Dp,
    onStartEdit: () -> Unit,
    onDone: () -> Unit,
    onResetAlphabetical: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .padding(start = 24.dp, end = endPad, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Favoriler başlığında yıldız ikonu yok; yalnızca yazı.
            Text(
                str(R.string.favorites),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground,
                modifier = Modifier.weight(1f)
            )
            if (editMode) {
                TextButton(onClick = onResetAlphabetical) {
                    Text(str(R.string.sort_a_z), fontSize = 14.sp, maxLines = 1)
                }
                TextButton(onClick = onDone) {
                    Text(str(R.string.done), fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            } else if (count > 1) {
                TextButton(onClick = onStartEdit) {
                    Text(str(R.string.sort), fontSize = 14.sp, maxLines = 1)
                }
            }
        }
        if (editMode) {
            Text(
                str(R.string.to_reorder_long_press_a),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
            )
        }
    }
}

/** Sürükle-bırak durumu: sürüklenen satır, parmak ofseti ve çalışma sırası. */
@Stable
private class FavDragState {
    var activeKey by mutableStateOf<String?>(null)
    var offset by mutableFloatStateOf(0f)
    var settling by mutableStateOf(false)
    var order by mutableStateOf<List<ListEntry>?>(null)
}

/**
 * Sıralama modunda favori satırı: satıra uzun basıp sürükleyince kalkar, diğer satırlar kayarak
 * yer açar; sağdaki ⇅ simgesi sürüklenebilir olduğunu gösterir.
 */
@Composable
private fun FavoriteReorderRow(
    contact: Contact,
    nameSp: Int,
    dragging: Boolean,
    dragOffset: () -> Float,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(12.dp)
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val cancel by rememberUpdatedState(onDragCancel)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer {
                if (dragging) {
                    translationY = dragOffset()
                    scaleX = 1.02f
                    scaleY = 1.02f
                    shadowElevation = 12.dp.toPx()
                    this.shape = shape
                }
            }
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .clip(shape)
            .background(if (dragging) colors.surfaceContainerHigh else colors.surfaceContainer)
            .pointerInput(contact.key) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        start()
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        move(amount.y)
                    },
                    onDragEnd = { end() },
                    onDragCancel = { cancel() }
                )
            }
            .heightIn(min = 64.dp)
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(name = contact.name, photoUri = contact.photoUri, size = 40.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            text = contact.name,
            fontSize = nameSp.sp,
            lineHeight = (nameSp * 1.3f).sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = colors.onSurface,
            modifier = Modifier.weight(1f)
        )
        // ⇅ sürükleme simgesi (yalnızca görsel; tüm satır sürüklenebilir).
        Column(
            modifier = Modifier.padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Rounded.KeyboardArrowUp,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Kişi detay alt sayfası: üstte avatar + ad + numara, altta yan yana ikon + yazı kutucukları
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ContactDetailSheet(
    contact: Contact,
    vm: MainViewModel,
    settings: AppSettings,
    onCall: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val tileColor = if (settings.darkTheme) colors.surfaceContainerHighest else colors.surface
    val iconTint = actionIconGreen(settings.darkTheme)
    val softGreen = detailSoftGreen(settings.darkTheme)
    val copyTint = copyIconGray(settings.darkTheme)
    val labelColor = actionLabelColor(settings.darkTheme)
    val onVideoCall = rememberDirectVideoCall()

    // Aktif numara = rehberdeki varsayılan numara (listede her zaman ilk sıradadır). Varsayılan numara
    // artık kişi düzenleme ekranından seçilir; kartta numara satırına dokunmak doğrudan o numarayı arar.
    val active: PhoneNumber? = contact.phones.firstOrNull()

    // Detaylar kişiye dokununca arka planda çekilir; önbellekteyse ilk karede hazırdır.
    val details by produceState<ContactDetails?>(
        initialValue = vm.cachedDetails(contact.id),
        contact.id,
        vm.detailsVersion
    ) {
        value = vm.loadDetails(contact.id)
    }
    val ringtoneName by produceState<String?>(null, contact.id, vm.detailsVersion) {
        value = ContactRingtone.load(context, contact.id)?.let { ContactRingtone.title(context, it) }
    }

    // Kartta tam boy fotoğraf; düzenleme sonrası yenilenir.
    val cardPhoto by produceState(contact.photoUri, contact.id, vm.detailsVersion, AvatarCache.version) {
        value = ContactPhoto.fullUri(context, contact.id)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceVariant
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Avatar(name = contact.name, photoUri = cardPhoto, size = 72.dp, highRes = true)
            Spacer(Modifier.height(12.dp))
            Text(
                text = contact.name,
                fontSize = settings.nameSp.sp,
                lineHeight = (settings.nameSp * 1.3f).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = colors.onSurface,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            // Seçili / aktif numara: liste ayarından bağımsız olarak burada her zaman görünür.
            // "Kopyala" kutucuğu kaldırıldı: numaraya uzun basınca kopyalanır.
            Text(
                text = active?.number.orEmpty(),
                fontSize = settings.phoneSp.sp,
                lineHeight = (settings.phoneSp * 1.35f).sp,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { active?.let { copyNumber(context, it.number) } },
                        onLongClickLabel = str(R.string.copy_number)
                    )
            )
            active?.label?.let { label ->
                Text(
                    text = label,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActionTile(
                    label = str(R.string.call_2),
                    icon = Icons.Rounded.Call,
                    tileColor = tileColor,
                    iconTint = iconTint,
                    labelColor = labelColor,
                    onClick = { active?.let { onCall(it.digits) } },
                    modifier = Modifier.weight(1f)
                )
                ActionTile(
                    label = str(R.string.message),
                    icon = AppIcons.MessageBubble,
                    tileColor = tileColor,
                    iconTint = iconTint,
                    labelColor = labelColor,
                    onClick = { active?.let { sendSms(context, it.digits) } },
                    modifier = Modifier.weight(1f)
                )
                ActionTile(
                    label = str(R.string.video),
                    icon = AppIcons.Videocam,
                    tileColor = tileColor,
                    iconTint = iconTint,
                    labelColor = labelColor,
                    onClick = { active?.let { onVideoCall(it.digits) } },
                    modifier = Modifier.weight(1f)
                )
                ActionTile(
                    label = str(R.string.edit),
                    icon = Icons.Rounded.Edit,
                    tileColor = tileColor,
                    iconTint = iconTint,
                    labelColor = labelColor,
                    onClick = { editContactInApp(contact) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Birden fazla numara varsa: hepsi listelenir, dokunulan numara doğrudan aranır.
            if (contact.phones.size > 1) {
                Spacer(Modifier.height(24.dp))
                Text(
                    text = str(R.string.phone_numbers_x, contact.phones.size),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, bottom = 8.dp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tileColor)
                ) {
                    contact.phones.forEach { phone ->
                        PhoneCallRow(
                            phone = phone,
                            phoneSp = settings.phoneSp,
                            accent = iconTint,
                            onCall = { onCall(phone.digits) }
                        )
                    }
                }
            }

            // WhatsApp kartı: rehberdeki WhatsApp kayıtları varsa doğrudan sohbet / sesli / görüntülü
            // arama açılır. "Gizle" ayarı açıkken yalnızca hasWhatsApp == true kişilerde görünür;
            // detaylar (tek IO sorgusu, önbellekli) yüklenene kadar da gösterilmez → titreme olmaz.
            val showWhatsApp = when {
                active == null -> false
                !settings.hideWhatsAppIfMissing -> true
                else -> details?.hasWhatsApp == true
            }
            if (showWhatsApp && active != null) {
                WhatsAppCard(
                    contactId = contact.id,
                    number = active.digits,
                    entries = details?.whatsapp.orEmpty(),
                    singlePhone = contact.phones.size == 1,
                    tileColor = tileColor,
                    iconTint = softGreen,
                    labelColor = labelColor
                )
            }

            // Rehberde kayıtlı diğer bilgiler: yalnızca dolu olanlar gösterilir.
            details?.let { d ->
                if (!d.isEmpty) {
                    ContactDetailSections(
                        details = d,
                        tileColor = tileColor,
                        iconTint = softGreen,
                        copyTint = copyTint,
                        onEmail = { sendEmail(context, it) },
                        onMap = { openMap(context, it) },
                        onCopy = { label, text -> copyText(context, label, text, str(R.string.x_copied, label)) }
                    )
                }
            }

            ringtoneName?.let { name ->
                DetailCard(str(R.string.custom_ringtone), tileColor) {
                    DetailRow(item = DetailItem(name, null), copyTint = copyTint)
                }
            }
        }
    }
}

/** WhatsApp bölümü: Mesaj gönder · Sesli ara · Görüntülü ara (üstteki 4 kutucuktan bağımsız). */
@Composable
private fun WhatsAppCard(
    contactId: Long,
    number: String,
    entries: List<WhatsAppEntry>,
    singlePhone: Boolean,
    tileColor: Color,
    iconTint: Color,
    labelColor: Color
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Dokunma anında Data satırları yeniden okunur (kişinin tüm ham kayıtları); önbellek eskimiş olabilir.
    val withRows: ((List<WhatsAppEntry>) -> Unit) -> Unit = { action ->
        scope.launch {
            action(ContactDetailsRepository.load(context, contactId).whatsapp.ifEmpty { entries })
        }
    }
    DetailCard(str(R.string.whatsapp), tileColor, icon = AppIcons.ChatCall, iconTint = iconTint) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActionTile(
                label = str(R.string.message),
                icon = AppIcons.OutlinedMessage,
                tileColor = Color.Transparent,
                iconTint = iconTint,
                labelColor = labelColor,
                onClick = {
                    withRows { rows ->
                        openWhatsAppChat(context, number, findWhatsAppEntry(rows, WaKind.CHAT, number, singlePhone))
                    }
                },
                modifier = Modifier.weight(1f)
            )
            ActionTile(
                label = str(R.string.voice_call),
                icon = AppIcons.OutlinedCall,
                tileColor = Color.Transparent,
                iconTint = iconTint,
                labelColor = labelColor,
                onClick = { withRows { startWhatsAppCall(context, WaKind.VOICE, number, it, singlePhone) } },
                modifier = Modifier.weight(1f)
            )
            ActionTile(
                label = str(R.string.video),
                icon = AppIcons.OutlinedVideocam,
                tileColor = Color.Transparent,
                iconTint = iconTint,
                labelColor = labelColor,
                onClick = { withRows { startWhatsAppCall(context, WaKind.VIDEO, number, it, singlePhone) } },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** E-posta, adres, özel günler, şirket/unvan ve notlar: dolu bölümler koyu kartlar halinde. */
@Composable
private fun ContactDetailSections(
    details: ContactDetails,
    tileColor: Color,
    iconTint: Color,
    copyTint: Color,
    onEmail: (String) -> Unit,
    onMap: (String) -> Unit,
    onCopy: (label: String, text: String) -> Unit
) {
    if (details.emails.isNotEmpty()) {
        DetailCard(str(R.string.email), tileColor, icon = AppIcons.OutlinedMail, iconTint = iconTint) {
            details.emails.forEachIndexed { i, item ->
                if (i > 0) DetailDivider()
                DetailRow(
                    item = item,
                    copyTint = copyTint,
                    onClick = { onEmail(item.value) },
                    onCopy = { onCopy(str(R.string.email_address), item.value) }
                )
            }
        }
    }
    if (details.addresses.isNotEmpty()) {
        DetailCard(str(R.string.address), tileColor, icon = AppIcons.OutlinedLocation, iconTint = iconTint) {
            details.addresses.forEachIndexed { i, item ->
                if (i > 0) DetailDivider()
                DetailRow(
                    item = item,
                    copyTint = copyTint,
                    onClick = { onMap(item.value) },
                    onCopy = { onCopy(str(R.string.address), item.value) }
                )
            }
        }
    }
    if (details.events.isNotEmpty()) {
        DetailCard(str(R.string.birthday_and_special_dates), tileColor, icon = AppIcons.OutlinedGift, iconTint = iconTint) {
            details.events.forEachIndexed { i, item ->
                if (i > 0) DetailDivider()
                DetailRow(item = item, copyTint = copyTint)
            }
        }
    }
    if (details.organizations.isNotEmpty()) {
        DetailCard(str(R.string.company_job_title), tileColor) {
            details.organizations.forEachIndexed { i, item ->
                if (i > 0) DetailDivider()
                DetailRow(item = item, copyTint = copyTint)
            }
        }
    }
    if (details.notes.isNotEmpty()) {
        DetailCard(str(R.string.note), tileColor) {
            details.notes.forEachIndexed { i, note ->
                if (i > 0) DetailDivider()
                DetailRow(item = DetailItem(note, null), copyTint = copyTint)
            }
        }
    }
}

/** WhatsApp bölüm başlığı ikonunun yeşil tonu. */

/**
 * Başlık + koyu yuvarlak köşeli kart (aksiyon kutucuklarıyla aynı yüzey rengi).
 * [icon] verilirse başlığın hemen soluna, dikeyde ortalı 20 dp ikon ve 8 dp boşluk eklenir.
 */
@Composable
private fun DetailCard(
    title: String,
    tileColor: Color,
    icon: ImageVector? = null,
    iconTint: Color = Color.Unspecified,
    image: androidx.compose.ui.graphics.ImageBitmap? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Spacer(Modifier.height(20.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (image != null) {
            androidx.compose.foundation.Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tileColor),
        content = content
    )
}

@Composable
private fun DetailDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

/**
 * Tek bilgi satırı (etiket üstte, değer altta). [onClick] varsa satır dokunulabilir (e-posta / harita),
 * [onCopy] varsa sağda kopyala ikonu çıkar; satıra uzun basmak da kopyalar.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailRow(
    item: DetailItem,
    copyTint: Color,
    onClick: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val rowModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .let {
            if (onClick != null || onCopy != null) {
                it.combinedClickable(
                    enabled = true,
                    role = Role.Button,
                    onClick = { onClick?.invoke() },
                    onLongClick = onCopy,
                    onLongClickLabel = if (onCopy != null) str(R.string.copy) else null
                )
            } else {
                it
            }
        }
        .padding(start = 16.dp, end = if (onCopy != null) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp)

    Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            item.label?.let { label ->
                Text(text = label, fontSize = 14.sp, color = colors.onSurfaceVariant)
            }
            Text(
                text = item.value,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                color = colors.onSurface
            )
        }
        if (onCopy != null) {
            IconButton(onClick = onCopy) {
                Icon(
                    AppIcons.OutlinedCopy,
                    contentDescription = str(R.string.copy),
                    tint = copyTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** Kişi kartındaki numara satırı: dokununca doğrudan o numara aranır. */
@Composable
private fun PhoneCallRow(
    phone: PhoneNumber,
    phoneSp: Int,
    accent: Color,
    onCall: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = str(R.string.call_2), onClick = onCall)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Call,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.padding(10.dp).size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = phone.number,
                fontSize = phoneSp.sp,
                lineHeight = (phoneSp * 1.3f).sp,
                fontWeight = if (phone.isPrimary) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurface
            )
            val sub = listOfNotNull(phone.label, if (phone.isPrimary) str(R.string.default_2) else null)
            if (sub.isNotEmpty()) {
                Text(
                    text = sub.joinToString(" · "),
                    fontSize = 14.sp,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

/** Yuvarlatılmış köşeli aksiyon kutucuğu: üstte yeşil standart boyutlu ikon, altta kısa tek satırlık yazı. */
@Composable
private fun ActionTile(
    label: String,
    icon: ImageVector,
    tileColor: Color,
    iconTint: Color,
    labelColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    labelMaxLines: Int = 1
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tileColor)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = labelColor,
            textAlign = TextAlign.Center,
            maxLines = labelMaxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}
