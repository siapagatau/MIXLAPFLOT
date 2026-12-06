package com.kendang.realpads

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kendang.realpads.skin.MixerBridge
import com.kendang.realpads.skin.SkinBinding
import com.kendang.realpads.skin.SkinHost
import com.kendang.realpads.skin.SkinLoadingScreen
import com.kendang.realpads.skin.SkinManager
import com.kendang.realpads.skin.SkinPickerDialog
import com.kendang.realpads.skin.SkinUiState
import com.kendang.realpads.skin.SkinZones
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private var hasMicPermission by mutableStateOf(false)

    // True kalau user menekan switch Floating sebelum izin mic ada - begitu
    // izin diberikan, alur Floating dilanjutkan otomatis.
    private var pendingFloating = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted && pendingFloating) requestFloatingMode()
        pendingFloating = false
    }

    // Panel floating butuh 2 izin: notifikasi (Android 13+, wajib buat
    // foreground service-nya) dan "gambar di atas app lain". Alurnya:
    // minta notifikasi dulu (kalau perlu) -> baru cek/minta izin overlay ->
    // baru nyalain FloatingWindowService. Ini SAMA SEKALI gak nyentuh
    // AudioEngine, jadi gak ada risiko nambah delay mic.
    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> proceedToOverlayCheck() }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { if (Settings.canDrawOverlays(this)) startFloatingService(this) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    fun requestFloatingMode() {
        // Foreground service bertipe microphone WAJIB punya izin RECORD_AUDIO
        // (Android 14+ langsung crash kalau belum), jadi minta dulu.
        if (!hasMicPermission) {
            pendingFloating = true
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        proceedToOverlayCheck()
    }

    private fun proceedToOverlayCheck() {
        if (Settings.canDrawOverlays(this)) {
            startFloatingService(this)
        } else {
            overlayPermissionLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
    }

    // Mode FULL LAYAR (FullscreenState): nyala = isi memenuhi sampai area poni/kamera; mati = seperti biasa.
    fun applyWindowMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                if (FullscreenState.on) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            window.attributes = lp
        }
        applyImmersive()
    }

    // Layar penuh (potret): sembunyikan status/navigation bar (muncul sementara bila digeser dari tepi).
    private fun applyImmersive() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()   // dialog/izin bisa mengembalikan bar -> sembunyikan lagi
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Seperti DTX: konten edge-to-edge, jarak aman diatur sendiri lewat safeDrawingPadding.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Output mic->speaker memakai Usage::Media (lihat openStreams() di
        // KaraokeEngine.cpp), jadi tombol fisik volume harus ke STREAM_MUSIC.
        // Dulu diarahkan ke STREAM_ALARM (sisa percobaan lama) -> tombol
        // malah menaikkan volume alarm, bukan suara mic.
        volumeControlStream = AudioManager.STREAM_MUSIC

        ThemeState.load(this)
        FullscreenState.load(this)
        applyWindowMode()

        hasMicPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            MaterialTheme {
                MixerScreen(
                    hasMicPermission = hasMicPermission,
                    onRequestPermission = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onRequestFloatingMode = { requestFloatingMode() },
                )
            }
        }

        // Minta izin mic langsung saat app pertama kali dibuka.
        if (!hasMicPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        // Visual sentuhan global (sama dengan APK DTX): overlay di atas seluruh konten, tidak menangani input.
        val fxOverlay = TouchFxOverlay(this)
        touchFxOverlay = fxOverlay
        addContentView(
            fxOverlay,
            android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val appCtx = applicationContext
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            val loaded = TouchFxState.loadFromDisk(appCtx)
            android.os.Handler(android.os.Looper.getMainLooper()).post { TouchFxState.applyLoaded(loaded) }
        }
    }

    private var touchFxOverlay: TouchFxOverlay? = null

    // Hanya MEMBACA event setelah jalur normal (kontrol/audio/UI) selesai - tidak mengubah,
    // menunda, atau mengonsumsi sentuhan.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(ev)
        try { touchFxOverlay?.onTouch(ev) } catch (_: Throwable) {}
        return handled
    }

    // ---- YouTube di latar belakang ----
    // App ditinggalkan saat YouTube diputar -> service pemutar (notifikasi media) dinyalakan supaya suara tidak berhenti.
    // Dinyalakan di onPause (app masih di depan; Android 12+ melarang memulai foreground service dari latar belakang).
    override fun onPause() {
        super.onPause()
        YtWeb.flushCookies()   // login YouTube tidak hilang walau app dimatikan dari recent
        if (!isFinishing && YtUi.mode && YtWeb.hasView && !FloatingWindowService.running.value) {
            YtPlaybackService.start(this)
        }
    }

    override fun onStop() {
        super.onStop()
        YtWeb.flushCookies()
        if (YtUi.mode && YtWeb.hasView) YtWeb.keepAlive()
    }

    // Kembali ke app: notifikasi pemutar tidak perlu lagi (video tetap jalan di layar utama).
    override fun onResume() {
        super.onResume()
        YtPlaybackService.stop(this)
    }

    // Izin notifikasi (Android 13+) untuk notifikasi pemutar YouTube; terpisah dari alur floating.
    private val ytNotifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun requestYtNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ytNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Cache gambar skin di memori dilepas hanya bila sistem benar-benar kekurangan memori / app lama di latar belakang.
        // (Skin yang sedang tampil tetap memegang gambarnya sendiri; cache disk tetap ada, jadi paling buruk hanya memuat ulang sekali.)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            com.kendang.realpads.skin.SkinMemCache.clear()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Lepas engine hanya bila panel floating tidak sedang memakainya (floating tetap boleh jalan tanpa layar utama).
        if (!FloatingWindowService.running.value) {
            AudioEngine.nativeShutdown()
            // Pemutar YouTube ikut berhenti bila app benar-benar ditutup (dihapus dari recent / finish).
            // Bila sistem hanya membuang Activity sementara dan service pemutar masih jalan, video dibiarkan terus.
            if (isFinishing || !YtPlaybackService.running) {
                YtWeb.destroy()
                YtPlaybackService.stop(this)
            }
        }
    }
}

fun startFloatingService(context: Context) {
    ContextCompat.startForegroundService(context, Intent(context, FloatingWindowService::class.java))
}

fun stopFloatingService(context: Context) {
    context.stopService(Intent(context, FloatingWindowService::class.java))
}

// Knob EQ 0..1 -> gain asli -15..+15 dB (0.5 = tengah = 0dB/flat), persis
// rentang EQ channel strip Yamaha MG yang jadi acuan fitur ini.
fun eqKnobToDb(knob: Float): Float = (knob - 0.5f) * 30f
fun dbToEqKnob(db: Float): Float = db / 30f + 0.5f

// ---------------------------------------------------------------------------
// Kelompok mixer: MIC, REVERB, ECHO, EQ MIC, EQ AUDIO. Semua kelompok tampil SEKALIGUS (tanpa halaman) lewat MixerGrid (MixerPanel.kt),
// tiap kelompok punya judul + saklar ON/OFF sendiri. Nilai berkunci nama function -> sinkron dengan skin & panel floating.
// ---------------------------------------------------------------------------
class MixControl(val fn: String, val label: String, val bipolar: Boolean = false)   // bipolar = knob EQ (tengah = 0 dB)
class MixGroup(val title: String, val toggleFn: String, val controls: List<MixControl>)

val MixGroups: List<MixGroup> = listOf(
    MixGroup("MIC", "mic.toggle", listOf(MixControl("mic.volume", "VOLUME"), MixControl("mic.gate", "GATE"))),
    MixGroup(
        "REVERB", "reverb.toggle",
        listOf(
            MixControl("reverb.wet", "WET"), MixControl("reverb.dry", "DRY"), MixControl("reverb.width", "WIDTH"),
            MixControl("reverb.damp", "DAMP"), MixControl("reverb.room", "ROOM"), MixControl("reverb.cess", "CESS")
        )
    ),
    MixGroup(
        "ECHO", "echo.toggle",
        listOf(MixControl("echo.delay", "DELAY"), MixControl("echo.feedback", "FEEDBACK"), MixControl("echo.mix", "MIX"))
    ),
    MixGroup(
        "EQ MIC", "eqmic.toggle",
        listOf(MixControl("eqmic.low", "LOW", true), MixControl("eqmic.mid", "MID", true), MixControl("eqmic.high", "HIGH", true))
    ),
    MixGroup(
        "EQ AUDIO", "eqaudio.toggle",
        listOf(
            MixControl("eqaudio.gain", "GAIN", true), MixControl("eqaudio.sub", "SUB", true), MixControl("eqaudio.low", "LOW", true),
            MixControl("eqaudio.mid", "MID", true), MixControl("eqaudio.high", "HIGH", true)
        )
    ),
)

fun formatMixValue(fn: String, v: Float): String =
    if (fn.startsWith("eqmic.") || fn.startsWith("eqaudio.")) {
        val d = eqKnobToDb(v).roundToInt()
        if (d > 0) "+$d dB" else "$d dB"
    } else "${(v * 100).roundToInt()}%"

@Composable
fun MixerScreen(
    hasMicPermission: Boolean,
    onRequestPermission: () -> Unit,
    onRequestFloatingMode: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val floatingOn by FloatingWindowService.running.collectAsState()
    var showTheme by remember { mutableStateOf(false) }
    var showSkinPicker by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var classicBarVisible by remember { mutableStateOf(SkinManager.uiFlag(context, "classic_bar_visible", true)) }
    var skinBarVisible by remember { mutableStateOf(SkinManager.uiFlag(context, "bar_visible", true)) }
    // Gulir bersama: mixer (atas) + REVERB AUDIO + EQUALIZER 31 BAND (bawah, mode equalizer). Dipegang di sini supaya tombol
    // lompat di tab kanan bisa menggulirnya.
    val mainScroll = rememberScrollState()

    LaunchedEffect(Unit) { SkinManager.ensureLoaded(context) }
    // Skin gagal dimuat/dirender -> jatuh ke tampilan klasik; tampilkan alasannya (seperti APK DTX).
    val skinFailedReason = (SkinManager.state as? SkinManager.State.Failed)?.reason
    LaunchedEffect(skinFailedReason) {
        if (skinFailedReason != null) Toast.makeText(context, "Skin gagal dipakai: $skinFailedReason", Toast.LENGTH_LONG).show()
    }

    // Background gambar (Tema -> Background): dibaca & disalin ke internal storage (sama dengan DTX).
    LaunchedEffect(Unit) {
        val loadedBg = withContext(Dispatchers.IO) { BackgroundState.loadFromDisk(context) }
        BackgroundState.applyLoaded(loadedBg)
    }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                val decoded = bytes?.let { b -> withContext(Dispatchers.IO) { BackgroundState.decodeAndSave(context, b) } }
                if (decoded != null) BackgroundState.applyImage(context, decoded)
                else Toast.makeText(context, "Gagal muat gambar background", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val touchFxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?.let { TouchFxState.decodeAndSave(context, it) }
                }
                if (bmp != null) TouchFxState.applyImage(bmp)
                else Toast.makeText(context, "Gagal muat gambar sentuhan", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val skinUi = remember { SkinUiState() }
    val bridge = remember { MixerBridge(context.applicationContext, skinUi) }
    val onFloat = { if (floatingOn) stopFloatingService(context) else onRequestFloatingMode() }
    // REVERB AUDIO sekarang bekerja di pemutar YouTube app ini (Web Audio) - cukup saklar, tanpa izin rekam layar.
    val onSysReverbToggle = { YtReverb.toggle(context) }
    SideEffect {
        bridge.onSysReverb = onSysReverbToggle
        bridge.hasMicPermission = { hasMicPermission }
        bridge.requestMicPermission = onRequestPermission
        bridge.onFloating = onFloat
        bridge.onTheme = { showTheme = true }
        bridge.onSkinPick = { showSkinPicker = true }
    }
    SkinBinding(bridge, hasMicPermission)
    // Bagian CHANNEL / KOMPRESOR / EQUALIZER / FX tidak punya "mode" yang harus dinyalakan: semuanya langsung tampil di halaman
    // tunggal (MixAllPage.kt), baik di mode MIXER maupun di jendela MIXJOS (mode YOUTUBE). Saklar ON tiap bagian tetap ada.
    CompUi.ensureLoaded(context)
    FxUi.ensureLoaded(context)
    Eq31Ui.ensureLoaded(context)
    ChUi.ensureLoaded(context)
    // Mode PANGGUNG: live stage (foto/GIF/video + lampu) di ATAS mixer; mixer tetap penuh layar di bawahnya (gulir ke atas).
    StageUi.ensureLoaded(context)
    val stageMode = StageUi.cfg.mode
    val onStageMode = { StageUi.setMode(context, !StageUi.cfg.mode) }
    // Mode YOUTUBE: browser penuh. Dipilih lewat sakelar kiri-kanan [ MIXER | YOUTUBE ] di bagian ATAS layar.
    // ytLive = pemutar YouTube hidup; ytMode = browser sedang di DEPAN. Pindah ke MIXER hanya menyembunyikan browser (pemutar tetap
    // hidup di belakang), jadi kembali ke YOUTUBE melanjutkan halaman/video yang sama - tidak ke beranda, tidak memuat ulang.
    YtUi.ensureLoaded(context)
    val ytLive = YtUi.mode
    val ytMode = YtUi.browser
    val onSelectMode = { wantYt: Boolean ->
        if (wantYt != YtUi.browser) {
            if (wantYt) {
                // Menyalakan YouTube: minta izin notifikasi (Android 13+) supaya notifikasi pemutar latar belakang bisa tampil.
                if (!YtUi.mode) (context as? MainActivity)?.requestYtNotificationPermission()
                YtUi.showBrowser(context)
            } else {
                YtUi.showMixer()
            }
        }
    }
    // Browser tidak di depan (pindah ke MIXER / ditutup) -> jendela MIXJOS ikut tertutup.
    LaunchedEffect(ytMode) { if (!ytMode) MixjosUi.sheetOpen = false }
    // Lapisan MIXER mulai disusun begitu pertama kali tampil dan SETELAH itu tidak pernah dibuang (lihat catatan di lapisannya).
    // Bila app dibuka langsung di mode YOUTUBE, lapisan baru disusun saat pertama kali pindah ke MIXER (tidak membebani pembukaan YouTube).
    var mixerEverShown by remember { mutableStateOf(!ytMode) }
    LaunchedEffect(ytMode) { if (!ytMode) mixerEverShown = true }
    val mixerKept = mixerEverShown || !ytMode
    // MIXER tampil sementara YouTube masih hidup di belakang: halaman YouTube tetap mengukur level supaya meter CHANNEL hidup.
    DisposableEffect(ytLive, ytMode) {
        val meter = ytLive && !ytMode
        if (meter) ChUi.setMetering(true)
        onDispose { if (meter) ChUi.setMetering(false) }
    }

    // FULL LAYAR: bar atas (sakelar mode) dan strip bawah disembunyikan, isi memenuhi layar, tinggal PONI "MIXJOS" di tepi atas.
    // Poni diketuk -> bar atas turun dan strip bawah naik dengan animasi, MENUMPUK di atas isi (isi tidak bergeser / tidak diukur ulang,
    // jadi aman untuk WebView YouTube). Ketuk area gelap / panah / Kembali -> tertutup lagi.
    val fullscreen = FullscreenState.on
    var poniOpen by remember { mutableStateOf(false) }
    LaunchedEffect(fullscreen) {
        (context as? MainActivity)?.applyWindowMode()
        if (!fullscreen) poniOpen = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgColor)
            .windowInsetsPadding(
                if (fullscreen) WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                else WindowInsets.safeDrawing
            )
    ) {
        val skinState = SkinManager.state
        val loadingSkin = skinState is SkinManager.State.Loading && SkinManager.selectedId(context) != SkinManager.CLASSIC_ID
        val showActionStrip = true
        Column(modifier = Modifier.fillMaxSize()) {
            // Sakelar mode di atas: MIXER (kiri) <-> YOUTUBE (kanan). Penanda bergeser mengikuti pilihan.
            // Panah di ujung kanan = sembunyikan bar (full layar). Saat full layar bar ini tidak ada di sini (lihat overlay di bawah).
            if (!fullscreen) {
                ModeSwitchBar(
                    ytMode = ytMode, onSelect = onSelectMode,
                    onCollapse = { FullscreenState.set(context, true) }
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // BROWSER PENUH: WebView memenuhi area; semua setelan ada di jendela MIXJOS (tombol di bar bawah browser).
                // Dipasang TETAP selama pemutar hidup (ytLive), juga saat tampilan MIXER di depan: browser hanya tertutup layar mixer
                // di atasnya, WebView-nya tidak dicopot / dibuat ulang -> tidak ada loading ulang & kembali ke beranda.
                if (ytLive) {
                    YoutubeBrowser(YtHost.MAIN, Modifier.fillMaxSize(), visible = ytMode)
                }
                // Lapisan MIXER DIPERTAHANKAN: disusun sekali (saat pertama kali tampil), lalu tidak dibuang lagi ketika pindah ke YOUTUBE.
                // Sebelumnya dibuang + disusun ulang dari nol tiap pindah mode (skin dimuat lagi, layar tunggu, jeda sebelum mixer muncul).
                // Mode YOUTUBE: lapisan ini ditaruh DI BELAKANG browser (zIndex negatif) dan tidak digambar sama sekali (tanpa beban gambar);
                // kembali ke MIXER: langsung di depan lagi di frame yang sama, dengan skin, gulir, dan semua bagian persis seperti ditinggalkan.
                // Lapisan di depan menahan sentuhan supaya tidak tembus ke WebView di bawahnya.
                if (mixerKept) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(if (ytMode) -1f else 1f)
                            .drawWithContent { if (!ytMode) drawContent() }
                            .background(BgColor)
                            .pointerInput(Unit) { detectTapGestures { } }
                    ) {
                        if (loadingSkin) {
                            SkinLoadingScreen()
                        } else {
                            // HALAMAN TUNGGAL: mixer (skin / klasik) + CHANNEL + KOMPRESOR + EQUALIZER + FX, semua tampil, digulir.
                            MixAllPage(
                                ui = skinUi,
                                bridge = bridge,
                                onSysReverbToggle = onSysReverbToggle,
                                modifier = Modifier.fillMaxSize(),
                                scroll = mainScroll,
                                showMedia = true,
                                drawBackground = true
                            )
                        }
                    }
                }
            }
            // Browser penuh punya bar sendiri (mundur / beranda / muat ulang / MIXJOS / tutup) -> strip navigasi hanya di mode MIXER.
            if (showActionStrip && !ytMode && !fullscreen) {
                MixActionStrip(
                    floatingOn = floatingOn,
                    onFloating = onFloat,
                    stageMode = stageMode,
                    onStageMode = onStageMode,
                    onTheme = { showTheme = true },
                    onSkin = { showSkinPicker = true },
                    onReset = { showResetConfirm = true }
                )
            }
        }

        // ---- PONI + bar yang disembunyikan (hanya saat full layar) ----
        if (fullscreen) {
            BackHandler(enabled = poniOpen) { poniOpen = false }
            // Area gelap: ketuk di luar bar = tutup.
            AnimatedVisibility(visible = poniOpen, enter = fadeIn(tween(200)), exit = fadeOut(tween(180))) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f))
                        .pointerInput(Unit) { detectTapGestures { poniOpen = false } }
                )
            }
            // Poni: tab kecil di tengah atas (hilang saat bar terbuka).
            AnimatedVisibility(
                visible = !poniOpen,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = slideInVertically(tween(220)) { -it } + fadeIn(tween(220)),
                exit = slideOutVertically(tween(180)) { -it } + fadeOut(tween(180))
            ) {
                FullscreenPoni(open = false, onClick = { poniOpen = true })
            }
            // Bar atas turun dari atas.
            AnimatedVisibility(
                visible = poniOpen,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = slideInVertically(tween(260)) { -it } + fadeIn(tween(260)),
                exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(200))
            ) {
                ModeSwitchBar(
                    ytMode = ytMode,
                    onSelect = { want -> onSelectMode(want); poniOpen = false },
                    onCollapse = { poniOpen = false },
                    cutoutPad = true,
                    onExitFullscreen = { FullscreenState.set(context, false) }
                )
            }
            // Strip tombol bawah naik dari bawah (hanya mode MIXER, sama seperti strip biasa).
            AnimatedVisibility(
                visible = poniOpen && !ytMode,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(260)) { it } + fadeIn(tween(260)),
                exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(200))
            ) {
                MixActionStrip(
                    floatingOn = floatingOn,
                    onFloating = onFloat,
                    stageMode = stageMode,
                    onStageMode = onStageMode,
                    onTheme = { showTheme = true },
                    onSkin = { showSkinPicker = true },
                    onReset = { showResetConfirm = true }
                )
            }
        }

        // Jendela MIXJOS: naik dari bawah di atas browser penuh ATAU layar mixer.
        if (MixjosUi.sheetOpen && ytMode && ytLive) {
            MixjosSheet(
                ui = skinUi,
                bridge = bridge,
                onSysReverbToggle = onSysReverbToggle,
                onTheme = { showTheme = true },
                onSkin = { showSkinPicker = true },
                onResetAudio = { showResetConfirm = true }
            )
        }

        if (showSkinPicker) SkinPickerDialog(onDismiss = { showSkinPicker = false })

        if (showResetConfirm) {
            // Memakai AppDialog (sama dengan Warna Tema / Pilih Skin): isi bisa digulir, kiri-kanan simetris.
            AppDialog(
                title = "Reset Audio",
                onDismiss = { showResetConfirm = false },
                buttons = {
                    DialogButton("BATAL", { showResetConfirm = false })
                    DialogButton(
                        "RESET",
                        {
                            showResetConfirm = false
                            resetAllAudioSettings(context)
                            bridge.syncAll()
                            Toast.makeText(context, "Semua setelan audio direset", Toast.LENGTH_SHORT).show()
                        },
                        container = ThemeState.accentColor, contentColor = bestTextColorFor(ThemeState.accentColor)
                    )
                }
            ) {
                Text(
                    "Semua knob dan saklar audio kembali ke nilai awal: mixer, reverb audio, kompresor, equalizer 31 band, dan FX. " +
                        "Tema, skin, dan isi panggung tidak berubah.",
                    color = PadTextColor, fontSize = 13.sp
                )
            }
        }

        if (showTheme) {
            ColorPickerDialog(
                initial = ThemeState.accentColor,
                backgroundImage = BackgroundState.imageBitmap,
                backgroundOpacity = BackgroundState.opacity,
                padOpacity = BackgroundState.padOpacity,
                onDismiss = { showTheme = false },
                onConfirm = { color ->
                    ThemeState.set(context, color)
                    showTheme = false
                },
                onPickBackground = { backgroundPicker.launch(arrayOf("image/*")) },
                onClearBackground = { BackgroundState.clearImage(context) },
                onOpacityChange = { BackgroundState.setOpacity(context, it) },
                onPadOpacityChange = { BackgroundState.setPadOpacity(context, it) },
                touchFxPreview = TouchFxState.preview,
                touchFxSizeDp = TouchFxState.sizeDp,
                onPickTouchFx = { touchFxPicker.launch(arrayOf("image/*")) },
                onClearTouchFx = { TouchFxState.clearImage(context) },
                onTouchFxSizeChange = { TouchFxState.setSize(context, it) },
                touchFxFadeMs = TouchFxState.fadeMs,
                onTouchFxFadeChange = { TouchFxState.setFade(context, it) }
            )
        }
    }
}

// Panel mixer (MixerGrid) ada di MixerPanel.kt - dipakai SAMA oleh layar utama ini dan panel floating.

// Strip navigasi bawah (mode MIXER): FLOATING, PANGGUNG, TEMA, SKIN + tombol RESET (ikon). Hijau = aktif.
// YOUTUBE ada di sakelar kiri-kanan di atas layar; jendela MIXJOS hanya ada di mode YOUTUBE (di mode MIXER semua setelan sudah tampil).
// Semua tombol memakai BtnShape (persegi bersudut halus) - bentuk acuan untuk seluruh app.
@Composable
fun MixActionStrip(
    floatingOn: Boolean,
    onFloating: () -> Unit,
    stageMode: Boolean = false,
    onStageMode: () -> Unit = {},
    onTheme: () -> Unit = {},
    onSkin: () -> Unit = {},
    onReset: () -> Unit = {}
) {
    val padding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CtrlPanelColor)
            .padding(vertical = 5.dp, horizontal = GroupOuterPaddingH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GroupItemSpacing)
    ) {
        val btn = Modifier.weight(1f).height(40.dp)
        Button(
            onClick = onFloating,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (floatingOn) IndicatorGreen else PanelColor,
                contentColor = if (floatingOn) IndicatorGreenText else Color.White
            ),
            shape = BtnShape, contentPadding = padding, modifier = btn
        ) { Text("FLOATING", fontWeight = FontWeight.SemiBold, fontSize = AppTextSize, maxLines = 1, softWrap = false) }
        // PANGGUNG: live stage di atas mixer (layar green screen foto/GIF/video + lampu).
        Button(
            onClick = onStageMode,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (stageMode) IndicatorGreen else PanelColor,
                contentColor = if (stageMode) IndicatorGreenText else Color.White
            ),
            shape = BtnShape, contentPadding = padding, modifier = btn
        ) { Text("PANGGUNG", fontWeight = FontWeight.SemiBold, fontSize = AppTextSize, maxLines = 1, softWrap = false) }
        Button(
            onClick = onTheme,
            colors = ButtonDefaults.buttonColors(containerColor = PanelColor, contentColor = Color.White),
            shape = BtnShape, contentPadding = padding, modifier = btn
        ) { Text("TEMA", fontWeight = FontWeight.SemiBold, fontSize = AppTextSize, maxLines = 1, softWrap = false) }
        Button(
            onClick = onSkin,
            colors = ButtonDefaults.buttonColors(containerColor = PanelColor, contentColor = Color.White),
            shape = BtnShape, contentPadding = padding, modifier = btn
        ) { Text("SKIN", fontWeight = FontWeight.SemiBold, fontSize = AppTextSize, maxLines = 1, softWrap = false) }
        Button(
            onClick = onReset,
            colors = ButtonDefaults.buttonColors(containerColor = PanelColor, contentColor = Color.White),
            shape = BtnShape, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp).height(40.dp)
        ) { Icon(Icons.Filled.RestartAlt, "Reset audio", modifier = Modifier.size(20.dp)) }
    }
}

// Tab tipis di tepi kanan: sembunyi/tampil strip tombol bawah. Saat mode equalizer aktif ada segmen kedua (hijau):
// lompat ke bagian EQUALIZER (di bawah) / kembali ke mixer (di atas) - berguna bila skin hampir seluruhnya berisi kontrol sehingga susah digulir dengan jari.
@Composable
private fun BarToggleTab(
    barVisible: Boolean,
    onToggle: () -> Unit,
    eqMode: Boolean,
    eqAtBottom: Boolean,
    onEqJump: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.background(CtrlPanelColor)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(onToggle) { detectTapGestures(onTap = { onToggle() }) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (barVisible) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                contentDescription = if (barVisible) "Sembunyikan tombol bawah" else "Tampilkan tombol bawah",
                tint = if (barVisible) PadTextColor else TextDim,
                modifier = Modifier.size(16.dp)
            )
        }
        if (eqMode) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(onEqJump) { detectTapGestures(onTap = { onEqJump() }) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (eqAtBottom) Icons.Filled.ArrowDropUp else Icons.Filled.ArrowDropDown,
                    contentDescription = if (eqAtBottom) "Kembali ke mixer" else "Ke equalizer",
                    tint = IndicatorGreen,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
