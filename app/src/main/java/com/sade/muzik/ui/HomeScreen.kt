package com.mb.contact.app.ui

import com.mb.contact.app.str
import com.mb.contact.app.R
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import com.mb.contact.app.MainViewModel
import com.mb.contact.app.data.AppSettings
import com.mb.contact.app.data.RecentsTarget

/**
 * Sekme kimlikleri. Eski kayıtlı değerler (0 = Aramalar, 1 = Kişiler) bozulmasın diye
 * mevcut numaralar korunmuş, Tuş takımı 2 olarak eklenmiştir. Çubuktaki görsel sıra:
 * Tuşlar · Aramalar · Kişiler.
 */
object HomeTabs {
    const val RECENTS = 0
    const val CONTACTS = 1
    const val KEYPAD = 2
}

/**
 * Yüzen kapsül alt çubuğun kapladığı yükseklik (çubuk + alt boşluk + sistem gezinme çubuğu).
 * Listeler ve tuş takımı bunu alt dolgu olarak kullanır; son satırlar çubuğun altında kalmaz.
 */
val LocalBottomBarInset = staticCompositionLocalOf { 0.dp }

/** Kapsül çubuğun kendi yüksekliği (6 + 24 ikon + 2 + 16 yazı + 6) ≈ 58 dp + iç dolgu. */
private val CapsuleBarHeight = 62.dp
private val CapsuleBottomMargin = 12.dp

/**
 * Ana ekran: içerik tam ekran, alt ortada yüzen kapsül gezinme çubuğu
 * (Tuş takımı / Son aramalar / Kişiler). Aktif sekme kapsül içinde ayrı bir hap vurgusuyla belirir.
 */
@Composable
fun HomeScreen(
    vm: MainViewModel,
    settings: AppSettings,
    tab: Int,
    onTabChange: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenManage: () -> Unit,
    initialDial: String? = null,
    onDialConsumed: () -> Unit = {},
    recentsTarget: RecentsTarget? = null,
    onRecentsConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    // Aramalar, tuş takımı ve kişi satırlarındaki doğrudan arama davranışı tek yerde, ortak.
    val directCall = rememberDirectCall()
    // Sekme değişince kaydırma konumu / arama metni / yazılan numara gibi durumlar korunur.
    val stateHolder = rememberSaveableStateHolder()
    // Tuş takımındaki büyüteç: Kişiler sekmesine geçip arama kutusunu açar.
    var pendingContactSearch by rememberSaveable { mutableStateOf(false) }

    // Harici DIAL / tel: / CALL_BUTTON isteği: Tuş takımı sekmesini (numara yazılı) aç.
    LaunchedEffect(initialDial) {
        if (initialDial != null) onTabChange(HomeTabs.KEYPAD)
    }
    // Cevapsız arama bildirimi: Aramalar sekmesini aç (kaydırma CallsScreen'de, sonra hedef sıfırlanır).
    LaunchedEffect(recentsTarget) {
        if (recentsTarget != null) onTabChange(HomeTabs.RECENTS)
    }
    // Aramalar sekmesi görünürken (yeni cevapsız arama gelse de) cevapsız arama bildirimi paneli temizlenir.
    LaunchedEffect(tab, vm.calls.size) {
        if (tab == HomeTabs.RECENTS) com.mb.contact.app.call.CallNotifier.clearMissed(context)
    }
    // Tuş takımında canlı rehber eşleşmesi için kişiler (izin varsa) arka planda hazır tutulur.
    LaunchedEffect(tab) {
        if (tab == HomeTabs.KEYPAD && contactsGranted(context)) vm.ensureContacts()
    }
    // Tuş takımı / Son aramalar sekmesinde geri: varsayılan Kişiler sekmesine dön.
    BackHandler(enabled = tab != HomeTabs.CONTACTS) { onTabChange(HomeTabs.CONTACTS) }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomInset: Dp = CapsuleBarHeight + CapsuleBottomMargin + 12.dp + navBottom

    // Kararlı geri çağrılar: kapsül çubuk her içerik değişiminde yeniden çizilmez.
    val selectTab: (Int) -> Unit = remember(onTabChange) { { t: Int -> onTabChange(t) } }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Scaffold kaldırıldığı için içerik rengi elle verilir: aksi halde LocalContentColor varsayılanı
        // (siyah) kalır ve üstteki ara / ⋮ / + ikonları siyah zeminde görünmez olur.
        CompositionLocalProvider(
            LocalBottomBarInset provides bottomInset,
            LocalContentColor provides colors.onBackground
        ) {
            // Kısa (180 ms) çapraz geçiş: sekmeler arası akıcı ama gecikmesiz.
            Crossfade(
                targetState = tab,
                animationSpec = tween(180),
                label = "homeTab"
            ) { current ->
                stateHolder.SaveableStateProvider(current) {
                    Box(Modifier.fillMaxSize()) {
                        when (current) {
                            HomeTabs.KEYPAD -> DialpadScreen(
                                contacts = vm.phoneContacts,
                                settings = settings,
                                lastDialed = vm.lastDialed,
                                onCall = directCall,
                                onOpenSearch = {
                                    pendingContactSearch = true
                                    onTabChange(HomeTabs.CONTACTS)
                                },
                                onOpenSettings = onOpenSettings,
                                onOpenManage = onOpenManage,
                                initialNumber = initialDial.orEmpty(),
                                onInitialConsumed = onDialConsumed
                            )
                            HomeTabs.RECENTS -> CallsScreen(
                                vm = vm,
                                settings = settings,
                                directCall = directCall,
                                focusTarget = recentsTarget,
                                onFocusConsumed = onRecentsConsumed
                            )
                            else -> ContactsTab(
                                vm = vm,
                                settings = settings,
                                directCall = directCall,
                                onOpenSettings = onOpenSettings,
                                onOpenManage = onOpenManage,
                                openSearch = pendingContactSearch,
                                onOpenSearchConsumed = { pendingContactSearch = false }
                            )
                        }
                    }
                }
            }
        }

        CapsuleNavBar(
            tab = tab,
            darkTheme = settings.darkTheme,
            onSelect = selectTab,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = CapsuleBottomMargin)
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Yüzen kapsül alt gezinme çubuğu
// ---------------------------------------------------------------------------------------------

private class CapsuleItemDef(val tab: Int, val label: String, val icon: () -> ImageVector)

private val CapsuleItems get() = listOf(
    CapsuleItemDef(HomeTabs.KEYPAD, str(R.string.keypad_2)) { AppIcons.CapsuleKeypad },
    CapsuleItemDef(HomeTabs.RECENTS, str(R.string.recents)) { AppIcons.CapsuleRecents },
    CapsuleItemDef(HomeTabs.CONTACTS, str(R.string.contacts)) { AppIcons.CapsuleContacts }
)

/** Sıvı cam kapsülün renk takımı (koyu/OLED ve açık tema). */
private class GlassPalette(
    val fillTop: Color,
    val fillBottom: Color,
    val sheen: Color,
    val rim: List<Color>,
    val pillTop: Color,
    val pillBottom: Color,
    val pillRim: List<Color>,
    val active: Color,
    val inactive: Color
)

private val DarkGlass = GlassPalette(
    // Resimdeki gibi: neredeyse siyah, hafif mavimsi, yarı saydam gövde.
    fillTop = Color(0xFF2A2E36).copy(alpha = 0.90f),
    fillBottom = Color(0xFF07080B).copy(alpha = 0.97f),
    sheen = Color.White.copy(alpha = 0.13f),
    // Kenarda ışık yakalayan ince parlak çerçeve: uçlarda parlak, ortada sönük.
    rim = listOf(
        Color.White.copy(alpha = 0.62f),
        Color.White.copy(alpha = 0.14f),
        Color.White.copy(alpha = 0.05f),
        Color.White.copy(alpha = 0.16f),
        Color.White.copy(alpha = 0.50f)
    ),
    pillTop = Color.White.copy(alpha = 0.24f),
    pillBottom = Color.White.copy(alpha = 0.10f),
    pillRim = listOf(
        Color.White.copy(alpha = 0.60f),
        Color.White.copy(alpha = 0.12f),
        Color.White.copy(alpha = 0.40f)
    ),
    active = Color.White,
    inactive = Color(0xFFC7CACF)
)

private val LightGlass = GlassPalette(
    fillTop = Color(0xFFFFFFFF).copy(alpha = 0.95f),
    fillBottom = Color(0xFFE6E7EC).copy(alpha = 0.97f),
    sheen = Color.White.copy(alpha = 0.55f),
    rim = listOf(
        Color.White.copy(alpha = 0.95f),
        Color.Black.copy(alpha = 0.06f),
        Color.Black.copy(alpha = 0.03f),
        Color.Black.copy(alpha = 0.07f),
        Color.White.copy(alpha = 0.90f)
    ),
    pillTop = Color.Black.copy(alpha = 0.09f),
    pillBottom = Color.Black.copy(alpha = 0.05f),
    pillRim = listOf(
        Color.White.copy(alpha = 0.95f),
        Color.Black.copy(alpha = 0.05f),
        Color.White.copy(alpha = 0.80f)
    ),
    active = Color(0xFF111114),
    inactive = Color(0xFF5E6168)
)

/** İçe doğru yarım çizgi kalınlığı kadar çekilmiş, tam yuvarlak uçlu ince parlak çerçeve. */
private fun DrawScope.glassRim(colors: List<Color>, strokePx: Float) {
    val half = strokePx / 2f
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = colors,
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height)
        ),
        topLeft = Offset(half, half),
        size = Size(size.width - strokePx, size.height - strokePx),
        cornerRadius = CornerRadius((size.height - strokePx) / 2f),
        style = Stroke(width = strokePx)
    )
}

@Composable
private fun CapsuleNavBar(
    tab: Int,
    darkTheme: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = if (darkTheme) DarkGlass else LightGlass
    val shape = RoundedCornerShape(percent = 50)
    val selectedIndex = CapsuleItems.indexOfFirst { it.tab == tab }.coerceAtLeast(0)
    // Seçili hap sekmeler arasında kayar; yay animasyonu hareket sırasında hapı hafif yatay gerer
    // (sıvı damla hissi), hedefe varınca eski ölçüsüne döner.
    val position by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 420f),
        label = "capsulePillPos"
    )
    val itemGap = 2.dp
    val count = CapsuleItems.size

    BoxWithConstraints(
        modifier = modifier
            // Dar ve toplu kapsül: ekran genişliğinin ~%70'i, en fazla 310 dp.
            .fillMaxWidth(0.70f)
            .widthIn(max = 310.dp)
            .height(CapsuleBarHeight)
            // Havada duran cam hissi veren yumuşak gölge (OLED'de siyaha karışır, açık temada belirir).
            .shadow(
                elevation = if (darkTheme) 10.dp else 14.dp,
                shape = shape,
                ambientColor = Color.Black,
                spotColor = Color.Black
            )
            .clip(shape)
            // Hafif saydam gövde: arkadaki içerik yalnızca belli belirsiz sezilir.
            .background(Brush.verticalGradient(listOf(glass.fillTop, glass.fillBottom)))
            .drawBehind {
                // Üstten gelen ışık yansıması (üst yarıda silinen beyaz parlama).
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(glass.sheen, Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.55f
                    )
                )
                glassRim(glass.rim, 1.3.dp.toPx())
                // İkinci, çok silik iç çerçeve: camın kalınlık hissi.
                val inset = 1.6.dp.toPx()
                drawRoundRect(
                    color = Color.White.copy(alpha = if (darkTheme) 0.05f else 0.35f),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = CornerRadius((size.height - inset * 2) / 2f),
                    style = Stroke(width = 0.8.dp.toPx())
                )
            }
            .padding(5.dp)
    ) {
        val itemWidth = (maxWidth - itemGap * (count - 1)) / count

        // Kayan cam hap (öğelerin arkasında).
        val distance = kotlin.math.abs(position - selectedIndex).coerceAtMost(1f)
        Box(
            Modifier
                .offset {
                    IntOffset(((itemWidth + itemGap).toPx() * position).roundToInt(), 0)
                }
                .width(itemWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleX = 1f + 0.10f * distance
                    scaleY = 1f - 0.05f * distance
                }
                .clip(shape)
                .background(Brush.verticalGradient(listOf(glass.pillTop, glass.pillBottom)))
                .drawBehind { glassRim(glass.pillRim, 1.dp.toPx()) }
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(itemGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (item in CapsuleItems) {
                val onClick = remember(item.tab, onSelect) { { onSelect(item.tab) } }
                CapsuleItem(
                    label = item.label,
                    icon = item.icon(),
                    selected = tab == item.tab,
                    activeColor = glass.active,
                    inactiveColor = glass.inactive,
                    // Yalnızca aktif sekmenin simgesi: seçili tema vurgu rengi (kişi listesindeki ahize ile aynı).
                    activeIconColor = callGreen(darkTheme),
                    onClick = onClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CapsuleItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    activeIconColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Simge rengi metinden ayrı: aktifken yeşil, pasifken metinle aynı (mevcut) pasif renk.
    val iconTint by animateColorAsState(
        targetValue = if (selected) activeIconColor else inactiveColor,
        animationSpec = tween(200),
        label = "capsuleIconTint"
    )
    val tint by animateColorAsState(
        targetValue = if (selected) activeColor else inactiveColor,
        animationSpec = tween(200),
        label = "capsuleTint"
    )
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(percent = 50))
            // Parlak ripple yok (OLED); geri bildirim kayan cam hapın kendisi.
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClickLabel = label,
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 1,
            softWrap = false,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = tint
        )
    }
}
