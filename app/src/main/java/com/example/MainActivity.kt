package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.alerts.SentinelNotificationManager
import com.example.data.ai.configureAppCheck
import com.example.domain.model.AlertCategory
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.SignalStatus
import com.example.domain.model.SourceId
import com.example.ui.AiPanelState
import com.example.ui.SentinelViewModel
import com.example.ui.components.DemoDataBanner
import com.example.ui.screens.AiAnalystChatBottomSheet
import com.example.ui.screens.ChartVisionBottomSheet
import com.example.ui.screens.CreatorsScreen
import com.example.ui.screens.DeepAnalysisBottomSheet
import com.example.ui.screens.FeedImportBottomSheet
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LegalDisclaimerDialog
import com.example.ui.screens.MoversScreen
import com.example.ui.screens.PrivacyBottomSheet
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.SignalsScreen
import com.example.ui.screens.SystemHealthBottomSheet
import com.example.ui.screens.TrackedCallsScreen
import com.example.ui.screens.UnifiedSettingsBottomSheet
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SentinelTheme
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader

private enum class SentinelDestination(
    val route: String,
    val labelAr: String,
    val icon: ImageVector
) {
    HOME("home", "الرئيسية", Icons.Default.Home),
    SCANNER("scanner", "ماسح 15د", Icons.Default.Radar),
    MOVERS("movers", "المتحركون", Icons.AutoMirrored.Filled.ShowChart),
    SIGNALS("signals", "التوصيات", Icons.Default.Bolt),
    CALL_LOG("call_log", "السجل", Icons.AutoMirrored.Filled.FactCheck),
    CREATORS("creators", "الأشخاص", Icons.Default.Groups)
}

class MainActivity : ComponentActivity() {

    private val deepLinkTarget = mutableStateOf<Pair<String?, String?>>(null to null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        SentinelNotificationManager.ensureChannelsCreated(this)
        updateDeepLinkFromIntent(intent)
        enableEdgeToEdge()
        setContent {
            val vm: SentinelViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            val layoutDirection = if (settings.appLanguage == AppLanguage.AR) {
                LayoutDirection.Rtl
            } else {
                LayoutDirection.Ltr
            }
            SentinelTheme(darkTheme = darkTheme) {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                    SentinelAppShell(
                        viewModel = vm,
                        deepLink = deepLinkTarget.value,
                        onConsumeDeepLink = { deepLinkTarget.value = null to null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        updateDeepLinkFromIntent(intent)
    }

    private fun updateDeepLinkFromIntent(intent: Intent?) {
        val sym = intent?.getStringExtra(SentinelNotificationManager.EXTRA_OPEN_SYMBOL)
        val cat = intent?.getStringExtra(SentinelNotificationManager.EXTRA_OPEN_CATEGORY)
        if (!sym.isNullOrBlank() || !cat.isNullOrBlank()) {
            deepLinkTarget.value = sym to cat
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SentinelAppShell(
    viewModel: SentinelViewModel = viewModel(),
    deepLink: Pair<String?, String?> = null to null,
    onConsumeDeepLink: () -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: SentinelDestination.HOME.route

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val geminiQuota by viewModel.geminiQuota.collectAsStateWithLifecycle()
    val posts by viewModel.posts.collectAsStateWithLifecycle()
    val signals by viewModel.signals.collectAsStateWithLifecycle()
    val pagedCalls by viewModel.pagedCalls.collectAsStateWithLifecycle()
    val callsTotalCount by viewModel.callsTotalCount.collectAsStateWithLifecycle()
    val pagedPaperTrades by viewModel.pagedPaperTrades.collectAsStateWithLifecycle()
    val paperTradesTotalCount by viewModel.paperTradesTotalCount.collectAsStateWithLifecycle()
    val paperSummary by viewModel.paperSummary.collectAsStateWithLifecycle()
    val pagedEvents by viewModel.pagedEvents.collectAsStateWithLifecycle()
    val eventsTotalCount by viewModel.eventsTotalCount.collectAsStateWithLifecycle()
    val isVerifyingCalls by viewModel.isVerifyingCalls.collectAsStateWithLifecycle()
    val creators by viewModel.creators.collectAsStateWithLifecycle()
    val candidates by viewModel.candidates.collectAsStateWithLifecycle()
    val marketTicks by viewModel.liveMarketTicks.collectAsStateWithLifecycle()
    val binanceStatus by viewModel.binanceStatus.collectAsStateWithLifecycle()
    val binanceLatencyMs by viewModel.binanceLatencyMs.collectAsStateWithLifecycle()
    val wsState by viewModel.webSocketState.collectAsStateWithLifecycle()
    val countdown by viewModel.countdownSeconds.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.statusBannerMessage.collectAsStateWithLifecycle()
    val deepState by viewModel.deepAnalysisState.collectAsStateWithLifecycle()
    val chartState by viewModel.chartAnalysisState.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isChatLoading by viewModel.isChatLoading.collectAsStateWithLifecycle()
    val sourcesConfig by viewModel.sourcesConfig.collectAsStateWithLifecycle()
    val sourceStatuses by viewModel.sourceStatuses.collectAsStateWithLifecycle()
    val isDemoMode by viewModel.isDemoMode.collectAsStateWithLifecycle()
    val sourceTestMessages by viewModel.sourceTestMessages.collectAsStateWithLifecycle()
    val testingSourceId by viewModel.testingSourceId.collectAsStateWithLifecycle()
    val systemHealth by viewModel.systemHealth.collectAsStateWithLifecycle()
    val latestMoversRun by viewModel.latestMoversRun.collectAsStateWithLifecycle()
    val moverResults by viewModel.moverResults.collectAsStateWithLifecycle()
    val isMoversScanning by viewModel.isMoversScanning.collectAsStateWithLifecycle()
    val globalMacro by viewModel.globalMacro.collectAsStateWithLifecycle()
    val sniperOpportunities by viewModel.sniperOpportunities.collectAsStateWithLifecycle()
    val calibrationProfile by viewModel.calibrationProfile.collectAsStateWithLifecycle()
    val hyperliquidWhales by viewModel.hyperliquidWhales.collectAsStateWithLifecycle()
    val neuralTrainingStatus by viewModel.neuralTrainingStatus.collectAsStateWithLifecycle()

    var showFeedImportSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var settingsInitialTab by remember { mutableIntStateOf(0) }
    var showChartVisionSheet by remember { mutableStateOf(false) }
    var showAiChatSheet by remember { mutableStateOf(false) }
    var showSystemHealthSheet by remember { mutableStateOf(false) }
    var showPrivacySheet by remember { mutableStateOf(false) }
    var showLegalDialog by remember { mutableStateOf(false) }
    var selectedChartBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var focusedSymbol by remember { mutableStateOf<String?>(null) }
    var callLogInitialTab by remember { mutableIntStateOf(0) }
    var pendingEnableBackgroundService by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(bannerMessage) {
        bannerMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBannerMessage()
        }
    }

    // Notification Deep Link Navigation
    LaunchedEffect(deepLink) {
        val (targetSymbol, targetCategory) = deepLink
        if (!targetSymbol.isNullOrBlank() || !targetCategory.isNullOrBlank()) {
            focusedSymbol = targetSymbol
            val destination = when (targetCategory) {
                AlertCategory.STRONG_OPPORTUNITY.name -> SentinelDestination.SIGNALS.route
                AlertCategory.MOVERS_SCAN_COMPLETE.name -> SentinelDestination.MOVERS.route
                AlertCategory.LIQUIDITY_SWEEP_SNIPER.name -> SentinelDestination.HOME.route
                AlertCategory.PAPER_TRADE_UPDATE.name,
                AlertCategory.LIMIT_ENTRY_FILLED.name -> {
                    callLogInitialTab = 1
                    SentinelDestination.CALL_LOG.route
                }
                else -> SentinelDestination.SCANNER.route
            }
            navController.navigate(destination) {
                popUpTo(SentinelDestination.HOME.route) { saveState = true }
                launchSingleTop = true
            }
            onConsumeDeepLink()
        }
    }

    // Android 13+ POST_NOTIFICATIONS runtime request on first Foreground Service activation
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingEnableBackgroundService) {
            viewModel.setBackgroundServiceEnabled(true)
        } else if (!granted && pendingEnableBackgroundService) {
            scope.launch {
                snackbarHostState.showSnackbar("يلزم منح إذن الإشعارات لتشغيل خدمة المراقبة الدائمة في الخلفية.")
            }
        }
        pendingEnableBackgroundService = false
    }

    val handleToggleBackgroundService: (Boolean) -> Unit = { enable ->
        if (!enable) {
            viewModel.setBackgroundServiceEnabled(false)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !SentinelNotificationManager.hasPostNotificationPermission(context)
        ) {
            pendingEnableBackgroundService = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.setBackgroundServiceEnabled(true)
        }
    }

    // Zero-permission Document Picker for JSON/CSV/TXT Square post feeds
    val fileImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BufferedReader(InputStreamReader(stream)).readText()
                }.orEmpty()
            }.onSuccess { raw ->
                if (raw.isNotBlank()) {
                    viewModel.importRawPosts(raw, "ملف مستورد")
                }
            }
        }
    }

    // Zero-permission Android Photo Picker for Chart Screenshot Analysis
    val chartImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val src = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                    }
                } else {
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
            }.onSuccess { bmp ->
                selectedChartBitmap = bmp
                val topSym = candidates.firstOrNull()?.displayPair ?: "SOL/USDT"
                viewModel.analyzeChartBitmap(bmp, topSym)
            }
        }
    }

    val openManualOnBinance: (com.example.data.local.TradeSignalEntity) -> Unit = { sig ->
        viewModel.updateSignalStatus(sig.id, SignalStatus.ACTIVE_MANUAL)
        val url = "https://www.binance.com/en/futures/${sig.symbol}"
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        }
    }

    val triggerDeepAnalysisForSymbol: (String) -> Unit = { symbol ->
        val cand = candidates.firstOrNull { it.symbol == symbol }
        if (cand != null) {
            viewModel.requestDeepAnalysis(cand)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 840.dp

        Scaffold(
            containerColor = cs.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.background,
                        titleContentColor = cs.onBackground
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "SENTINEL",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = cs.primary
                            )
                            Text(
                                text = " AI",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = cs.secondary
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                settingsInitialTab = 0
                                showSettingsSheet = true
                            },
                            modifier = Modifier.testTag("topbar_sources_btn")
                        ) {
                            Icon(Icons.Default.Sensors, contentDescription = "المصادر", tint = cs.secondary)
                        }
                        IconButton(
                            onClick = { showFeedImportSheet = true },
                            modifier = Modifier.testTag("topbar_import_btn")
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = "استيراد منشورات", tint = cs.secondary)
                        }
                        IconButton(
                            onClick = {
                                settingsInitialTab = 1
                                showSettingsSheet = true
                            },
                            modifier = Modifier.testTag("topbar_settings_btn")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = "الإعدادات والمخاطر", tint = cs.primary)
                        }
                    }
                )
            },
            bottomBar = {
                if (!isWideScreen) {
                    NavigationBar(containerColor = cs.surface) {
                        SentinelDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (dest != SentinelDestination.CALL_LOG) {
                                        callLogInitialTab = 0
                                    }
                                    navController.navigate(dest.route) {
                                        popUpTo(SentinelDestination.HOME.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(dest.icon, contentDescription = dest.labelAr) },
                                label = {
                                    Text(
                                        text = dest.labelAr,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = cs.primary,
                                    selectedTextColor = cs.primary,
                                    indicatorColor = cs.primaryContainer,
                                    unselectedIconColor = cs.onSurfaceVariant,
                                    unselectedTextColor = cs.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWideScreen) {
                    NavigationRail(containerColor = cs.surface) {
                        SentinelDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (dest != SentinelDestination.CALL_LOG) {
                                        callLogInitialTab = 0
                                    }
                                    navController.navigate(dest.route) {
                                        popUpTo(SentinelDestination.HOME.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(dest.icon, contentDescription = dest.labelAr) },
                                label = { Text(dest.labelAr) }
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 860.dp)
                            .fillMaxSize()
                    ) {
                        if (isDemoMode) {
                            DemoDataBanner(
                                onOpenSources = {
                                    settingsInitialTab = 0
                                    showSettingsSheet = true
                                },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }

                        NavHost(
                            navController = navController,
                            startDestination = SentinelDestination.HOME.route,
                            modifier = Modifier.weight(1f)
                        ) {
                            composable(SentinelDestination.HOME.route) {
                                HomeScreen(
                                    settings = settings,
                                    binanceStatus = binanceStatus,
                                    binanceLatencyMs = binanceLatencyMs,
                                    wsState = wsState,
                                    countdownSeconds = countdown,
                                    isScanning = isScanning,
                                    posts = posts,
                                    marketTicks = marketTicks,
                                    candidates = candidates,
                                    signals = signals,
                                    paperSummary = paperSummary,
                                    sourceStatuses = sourceStatuses,
                                    geminiQuota = geminiQuota,
                                    onRefreshNow = { viewModel.runFullCycle() },
                                    onOpenImportFeed = { showFeedImportSheet = true },
                                    onOpenSourcesSettings = {
                                        settingsInitialTab = 0
                                        showSettingsSheet = true
                                    },
                                    onOpenSystemHealth = {
                                        viewModel.refreshSystemHealth()
                                        showSystemHealthSheet = true
                                    },
                                    onOpenPrivacy = { showPrivacySheet = true },
                                    onOpenChartScanner = { showChartVisionSheet = true },
                                    onOpenAiChat = { showAiChatSheet = true },
                                    onNavigateToScanner = { symbol ->
                                        focusedSymbol = symbol
                                        navController.navigate(SentinelDestination.SCANNER.route)
                                    },
                                    onNavigateToPaperLab = {
                                        callLogInitialTab = 1
                                        navController.navigate(SentinelDestination.CALL_LOG.route)
                                    },
                                    onToggleWatchlist = { sym -> viewModel.toggleWatchlist(sym) },
                                    onOpenPaperTrade = { sig -> viewModel.openPaperTrade(sig) },
                                    onGenerateSignal = { cand ->
                                        viewModel.generateSignalNow(cand)
                                        focusedSymbol = cand.symbol
                                        navController.navigate(SentinelDestination.SIGNALS.route)
                                    },
                                    onExecuteManualOnBinance = openManualOnBinance,
                                    onUpdateSignalStatus = { id, status -> viewModel.updateSignalStatus(id, status) },
                                    onRequestDeepAnalysis = triggerDeepAnalysisForSymbol,
                                    globalMacro = globalMacro,
                                    sniperOpportunities = sniperOpportunities,
                                    calibrationProfile = calibrationProfile,
                                    hyperliquidWhales = hyperliquidWhales,
                                    neuralTrainingStatus = neuralTrainingStatus,
                                    onRefreshMacroAndSniper = { viewModel.refreshMacroAndSniperNow() },
                                    onOpenPaperTradeFromSniper = { opp -> viewModel.openPaperTradeFromSniper(opp) }
                                )
                            }
                            composable(SentinelDestination.SCANNER.route) {
                                ScannerScreen(
                                    candidates = candidates,
                                    watchlistSymbols = settings.watchlistSymbols,
                                    focusedSymbol = focusedSymbol,
                                    countdownSeconds = countdown,
                                    isScanning = isScanning,
                                    onRefreshNow = { viewModel.runFullCycle() },
                                    onToggleWatchlist = { sym -> viewModel.toggleWatchlist(sym) },
                                    onGenerateSignal = { cand ->
                                        viewModel.generateSignalNow(cand)
                                        focusedSymbol = cand.symbol
                                        navController.navigate(SentinelDestination.SIGNALS.route)
                                    },
                                    onRequestDeepAnalysis = { cand ->
                                        viewModel.requestDeepAnalysis(cand)
                                    }
                                )
                            }
                            composable(SentinelDestination.MOVERS.route) {
                                MoversScreen(
                                    latestRun = latestMoversRun,
                                    results = moverResults,
                                    isScanning = isMoversScanning,
                                    settings = settings,
                                    onStartScan = { viewModel.startMoversScan() },
                                    onStopScan = { viewModel.stopMoversScan() },
                                    onOpenPaperTrade = { detail -> viewModel.openPaperTradeFromMoverDetail(detail) },
                                    onOpenSettings = {
                                        settingsInitialTab = 1
                                        showSettingsSheet = true
                                    }
                                )
                            }
                            composable(SentinelDestination.SIGNALS.route) {
                                SignalsScreen(
                                    signals = signals,
                                    watchlistSymbols = settings.watchlistSymbols,
                                    focusedSymbol = focusedSymbol,
                                    geminiQuota = geminiQuota,
                                    geminiEnabled = settings.geminiEnabled,
                                    onToggleWatchlist = { sym -> viewModel.toggleWatchlist(sym) },
                                    onOpenPaperTrade = { sig -> viewModel.openPaperTrade(sig) },
                                    onExecuteManualOnBinance = openManualOnBinance,
                                    onUpdateStatus = { id, status -> viewModel.updateSignalStatus(id, status) },
                                    onRequestDeepAnalysis = triggerDeepAnalysisForSymbol,
                                    onOpenChartScanner = { showChartVisionSheet = true }
                                )
                            }
                            composable(SentinelDestination.CALL_LOG.route) {
                                TrackedCallsScreen(
                                    calls = pagedCalls,
                                    paperTrades = pagedPaperTrades,
                                    paperSummary = paperSummary,
                                    suspicionEvents = pagedEvents,
                                    initialTab = callLogInitialTab,
                                    callsTotalCount = callsTotalCount,
                                    paperTradesTotalCount = paperTradesTotalCount,
                                    eventsTotalCount = eventsTotalCount,
                                    isVerifying = isVerifyingCalls,
                                    onVerifyNow = { viewModel.verifyTrackedCallsNow() },
                                    onClosePaperTradeManually = { id -> viewModel.closePaperTradeManually(id) },
                                    onLoadMoreCalls = { viewModel.loadMoreCalls() },
                                    onLoadMorePaperTrades = { viewModel.loadMorePaperTrades() },
                                    onLoadMoreEvents = { viewModel.loadMoreEvents() }
                                )
                            }
                            composable(SentinelDestination.CREATORS.route) {
                                CreatorsScreen(creators = creators)
                            }
                        }
                    }
                }
            }
        }
    }

    if (!settings.legalAccepted || showLegalDialog) {
        LegalDisclaimerDialog(
            requireAcceptance = !settings.legalAccepted,
            onAccept = {
                if (!settings.legalAccepted) {
                    viewModel.acceptLegalDisclaimer()
                }
                showLegalDialog = false
            },
            onDismiss = { showLegalDialog = false }
        )
    }

    if (showFeedImportSheet) {
        FeedImportBottomSheet(
            currentUrl = settings.externalFeedUrl,
            onDismiss = { showFeedImportSheet = false },
            onLoadDemo = { viewModel.reloadDemoStream() },
            onPickFile = {
                fileImportLauncher.launch(arrayOf("application/json", "text/plain", "text/csv", "*/*"))
            },
            onFetchUrl = { url -> viewModel.fetchExternalJsonFeed(url) },
            onImportRawText = { raw -> viewModel.importRawPosts(raw) }
        )
    }

    if (showSettingsSheet) {
        UnifiedSettingsBottomSheet(
            initialTab = settingsInitialTab,
            settings = settings,
            geminiQuota = geminiQuota,
            sourcesConfig = sourcesConfig,
            sourceStatuses = sourceStatuses,
            sourceTestMessages = sourceTestMessages,
            testingSourceId = testingSourceId,
            initialCryptoPanicKey = viewModel.getStoredApiKey(SourceId.CRYPTOPANIC),
            initialCoinGeckoKey = viewModel.getStoredApiKey(SourceId.COINGECKO_TRENDING),
            initialRedditClientId = viewModel.getStoredApiKey(SourceId.REDDIT),
            initialRedditClientSecret = viewModel.getStoredRedditSecret(),
            initialTelegramBotToken = viewModel.getStoredApiKey(SourceId.TELEGRAM),
            initialCoinGlassKey = viewModel.getStoredCoinGlassKey(),
            onDismiss = { showSettingsSheet = false },
            onSaveRiskSettings = { updated -> viewModel.saveRiskAndAlertSettings(updated) },
            onToggleBackgroundService = handleToggleBackgroundService,
            onToggleWatchlist = { sym -> viewModel.toggleWatchlist(sym) },
            onSaveSources = { cfg, cpKey, cgKey, rId, rSec, tgToken ->
                viewModel.saveSourcesAndCredentials(cfg, cpKey, cgKey, rId, rSec, tgToken)
            },
            onSaveCoinGlassKey = { key -> viewModel.saveCoinGlassKey(key) },
            onTestSource = { srcId, cfg, cpKey, cgKey, rId, rSec, tgToken ->
                viewModel.testSourceConnection(srcId, cfg, cpKey, cgKey, rId, rSec, tgToken)
            },
            onOpenManualImport = { showFeedImportSheet = true },
            onOpenSystemHealth = {
                viewModel.refreshSystemHealth()
                showSystemHealthSheet = true
            },
            onOpenPrivacy = { showPrivacySheet = true },
            onOpenLegal = { showLegalDialog = true },
            neuralTrainingStatus = neuralTrainingStatus,
            onResetNeuralWeights = { viewModel.resetNeuralWeights() }
        )
    }

    if (showSystemHealthSheet) {
        SystemHealthBottomSheet(
            snapshot = systemHealth,
            retentionDays = settings.postRetentionDays,
            onRefreshHealth = { viewModel.refreshSystemHealth() },
            onRunCleanupNow = { viewModel.runRetentionCleanupNow() },
            onOpenBatterySettings = { openBatteryOptimizationSettings(context) },
            onDismiss = { showSystemHealthSheet = false }
        )
    }

    if (showPrivacySheet) {
        PrivacyBottomSheet(
            onDeleteAllData = { viewModel.deleteAllUserData() },
            onOpenLegal = {
                showPrivacySheet = false
                showLegalDialog = true
            },
            onDismiss = { showPrivacySheet = false }
        )
    }

    if (deepState !is AiPanelState.Idle) {
        DeepAnalysisBottomSheet(
            state = deepState,
            onDismiss = { viewModel.clearDeepAnalysis() }
        )
    }

    if (showChartVisionSheet) {
        ChartVisionBottomSheet(
            selectedBitmap = selectedChartBitmap,
            state = chartState,
            onPickImage = {
                chartImagePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onDismiss = {
                showChartVisionSheet = false
                viewModel.clearChartAnalysis()
            }
        )
    }

    if (showAiChatSheet) {
        AiAnalystChatBottomSheet(
            messages = chatMessages,
            isLoading = isChatLoading,
            geminiQuota = geminiQuota,
            geminiEnabled = settings.geminiEnabled,
            onSendMessage = { q -> viewModel.sendChatMessage(q) },
            onDismiss = { showAiChatSheet = false }
        )
    }
}

private fun openBatteryOptimizationSettings(context: Context) {
    val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    val detailsIntent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    )
    runCatching { context.startActivity(batteryIntent) }
        .onFailure { runCatching { context.startActivity(detailsIntent) } }
}
