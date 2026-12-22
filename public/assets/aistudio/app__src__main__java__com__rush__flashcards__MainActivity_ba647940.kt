package com.rush.flashcards

import android.accounts.AccountManager
import android.app.Activity
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import com.rush.flashcards.data.drive.SyncState
import com.rush.flashcards.data.export.ExportFormat
import java.text.DateFormat
import java.util.Date
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.StudyCardFilter
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.CramSessionEngine
import com.rush.flashcards.ui.RushViewModel
import com.rush.flashcards.ui.components.InteractiveMoveBottomBar
import com.rush.flashcards.ui.components.InteractiveMoveTopBanner
import com.rush.flashcards.ui.components.QuickJumpDeckSheet
import com.rush.flashcards.ui.components.RushAmbientBackdrop
import com.rush.flashcards.ui.components.RushBrandIcon
import com.rush.flashcards.ui.navigation.RushRoutes
import com.rush.flashcards.ui.screens.*
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import com.rush.flashcards.ui.theme.RushTheme
import com.rush.flashcards.ui.theme.RushThemePreferences
import com.rush.flashcards.ui.theme.colorSchemeFor
import kotlinx.coroutines.launch
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.domain.SyncDevicePlatform
import com.rush.flashcards.domain.SyncResolutionChoice
import com.rush.flashcards.ui.components.RushDialog
import com.rush.flashcards.ui.guide.GuideController
import com.rush.flashcards.ui.guide.GuideOverlay
import com.rush.flashcards.ui.guide.LocalGuideController
import com.rush.flashcards.ui.guide.guideTarget

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val savedMode = RushThemePreferences.getSavedThemeMode(this)
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val initialTheme = savedMode?.let {
            RushThemePreferences.resolveThemeForStartup(savedMode = it, systemDark = systemDark)
        }
        val initialBackground = if (initialTheme != null) {
            colorSchemeFor(initialTheme).background
        } else {
            Color(0xFF050608)
        }
        window.setBackgroundDrawable(ColorDrawable(initialBackground.toArgb()))
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars =
            !(initialTheme?.isDark ?: true)
        enableEdgeToEdge()
        setContent {
            val vm: RushViewModel = viewModel()
            val isThemeReady by vm.isThemeReady.collectAsState()
            val themeMode by vm.themeMode.collectAsState()
            val textScale by vm.textScale.collectAsState()
            if (!isThemeReady) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(initialBackground)
                )
            } else {
                RushTheme(themeMode = themeMode, textScale = textScale) {
                    RushAmbientBackdrop {
                        RushAppShell(vm)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RushAppShell(vm: RushViewModel) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val allDecks by vm.allDecks.collectAsState()
    val destinationSearchIndex by vm.destinationSearchIndex.collectAsState()
    val activeMoveSession by vm.activeMoveSession.collectAsState()
    val blockedDeckIdsInMove by vm.blockedDeckIdsInMove.collectAsState()
    val currentMoveValidation by vm.currentMoveValidation.collectAsState()
    val currentMoveLocationTitle by vm.currentMoveLocationTitle.collectAsState()
    val isExecutingMove by vm.isExecutingMove.collectAsState()
    val totalCardCount by vm.totalCardCount.collectAsState()
    val topLevelDecks by vm.topLevelDecks.collectAsState()
    val favoriteDecks by vm.favoriteDecks.collectAsState()
    val categories by vm.categories.collectAsState()
    val heatmapCounts by vm.heatmapCounts.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val textScale by vm.textScale.collectAsState()
    val statusMessage by vm.statusMessage.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val canRedo by vm.canRedo.collectAsState()
    val driveStatus by vm.driveBackupStatus.collectAsState()
    val homeDiagnosticState by vm.homeDiagnosticState.collectAsState()
    val guideController = remember {
        GuideController(
            onGuideCompleted = { completedId ->
                vm.markGuideCompleted(completedId)
            }
        )
    }

    val googleAccountLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val accountName = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            if (!accountName.isNullOrBlank()) {
                vm.onGoogleAccountSelected(accountName)
            }
        }
    }

    val googleConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            vm.onGoogleConsentCompleted()
        }
    }

    LaunchedEffect(driveStatus.needsAccountSelection) {
        if (driveStatus.needsAccountSelection) {
            vm.consumeGoogleAccountSelectionRequest()
            googleAccountLauncher.launch(vm.createGoogleAccountChooserIntent())
        }
    }

    LaunchedEffect(driveStatus.pendingConsentIntent) {
        val intent = driveStatus.pendingConsentIntent
        if (intent != null) {
            vm.consumeGoogleConsentIntent()
            googleConsentLauncher.launch(intent)
        }
    }

    var pendingExportFormat by remember { mutableStateOf(ExportFormat.CSV) }
    var pendingExportDeckIds by remember { mutableStateOf<Set<String>?>(null) }
    var pendingExportIncludeProgress by remember { mutableStateOf(true) }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) {
            vm.exportDecksToUri(pendingExportFormat, pendingExportDeckIds, uri, pendingExportIncludeProgress)
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.handlePickedImportFile(uri) {
                navController.navigate(RushRoutes.HOME) { launchSingleTop = true }
            }
        }
    }



    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearStatusMessage()
        }
    }

    val drawerItems = listOf(
        Triple(RushRoutes.HOME, "Home", Icons.Rounded.Home),
        Triple(RushRoutes.ALL_DECKS, "Decks", Icons.Rounded.Style),
        Triple(RushRoutes.CATEGORIES, "Categories", Icons.Rounded.Folder),
        Triple(RushRoutes.FAVORITES, "Favorites", Icons.Rounded.Star),
        Triple(RushRoutes.RECENTLY_STUDIED, "Recent Activity", Icons.Rounded.History),
        Triple(RushRoutes.HISTORY, "Stats", Icons.Rounded.Insights),
        Triple(RushRoutes.IMPORT, "Import", Icons.Rounded.Download),
        Triple(RushRoutes.CREATE, "Create", Icons.Rounded.AddCircleOutline),
        Triple(RushRoutes.EXPORT, "Export", Icons.Rounded.Upload),
        Triple(RushRoutes.TRASH, "Trash", Icons.Rounded.Delete),
        Triple(RushRoutes.SETTINGS, "Settings", Icons.Rounded.Settings)
    )

    val currentBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStack?.destination?.route
    val currentRouteDeckId = currentBackStack?.arguments?.getString("deckId")
    var showSyncStatusDialog by remember { mutableStateOf(false) }
    var showQuickJumpSheet by remember { mutableStateOf(false) }

    val isMoveModeActive = activeMoveSession != null
    val isOnReviewerRoute = currentRoute == RushRoutes.REVIEWER ||
        currentRoute == RushRoutes.REVIEW_MAIN_DECK ||
        currentRoute == RushRoutes.REVIEW_CRAM
    var reviewerPreviousOwner by remember { mutableStateOf<String?>(null) }
    var reviewerCanGoPrevious by remember { mutableStateOf(false) }
    var reviewerGoPreviousAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(isOnReviewerRoute) {
        if (!isOnReviewerRoute) {
            reviewerPreviousOwner = null
            reviewerCanGoPrevious = false
            reviewerGoPreviousAction = null
        }
    }

    LaunchedEffect(isMoveModeActive, currentRoute, currentRouteDeckId) {
        if (!isMoveModeActive) {
            showQuickJumpSheet = false
            return@LaunchedEffect
        }
        val browsingDeckId = if (currentRoute == RushRoutes.DECK_DETAIL) currentRouteDeckId else null
        vm.updateMoveBrowsingLocation(browsingDeckId)
    }

    BackHandler(enabled = isMoveModeActive && navController.previousBackStackEntry == null) {
        vm.cancelMoveSession()
    }

    val themeTokens = LocalRushThemeTokens.current

    val isDrawerTargetOpen = drawerState.targetValue == DrawerValue.Open
    val isDrawerSettledOpen = drawerState.currentValue == DrawerValue.Open && !drawerState.isAnimationRunning

    LaunchedEffect(isDrawerTargetOpen, isDrawerSettledOpen) {
        guideController.onDrawerStateChanged(
            targetOpen = isDrawerTargetOpen,
            settledOpen = isDrawerSettledOpen
        )
    }

    LaunchedEffect(currentRoute) {
        guideController.onRouteChanged(currentRoute)
    }

    CompositionLocalProvider(LocalGuideController provides guideController) {
    Box(modifier = Modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !guideController.isActive,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = themeTokens.drawerContainer,
                drawerContentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp)
                ) {
                    RushBrandIcon(size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "RUSH",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            themeTokens.theme.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Spacer(Modifier.height(8.dp))
                drawerItems.forEach { (route, label, icon) ->
                    val drawerGuideTarget = GuideTargets.drawerTargetFor(route)
                    NavigationDrawerItem(
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(label) },
                        selected = currentRoute == route,
                        shape = RoundedCornerShape(14.dp),
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(
                                alpha = if (themeTokens.isGlossy) 0.72f else 0.90f
                            ),
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurface
                        ),
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(route) { launchSingleTop = true }
                        },
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .then(
                                if (drawerGuideTarget != null) {
                                    Modifier.guideTarget(drawerGuideTarget)
                                } else {
                                    Modifier
                                }
                            )
                    )
                }
            }
        }
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = themeTokens.topBarContainer,
                            titleContentColor = MaterialTheme.colorScheme.onBackground,
                            navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                            actionIconContentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        title = {
                            val titleText = drawerItems.firstOrNull { it.first == currentRoute }?.second
                                ?: when (currentRoute) {
                                    RushRoutes.SEARCH -> "Search"
                                    RushRoutes.DECK_NOTES -> "Deck Notes"
                                    RushRoutes.DIAGNOSTIC_INTRO,
                                    RushRoutes.DIAGNOSTIC_SESSION -> "Weekly Diagnostic"
                                    RushRoutes.DIAGNOSTIC_RESULTS -> "Diagnostic Results"
                                    else -> "RUSH"
                                }
                            if (currentRoute == RushRoutes.HOME) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    RushBrandIcon(size = 28.dp)
                                    Text("RUSH", fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Text(titleText, fontWeight = FontWeight.SemiBold)
                            }
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = { scope.launch { drawerState.open() } },
                                modifier = Modifier.guideTarget(GuideTargets.TOP_MENU)
                            ) {
                                Icon(Icons.Rounded.Menu, contentDescription = "Menu")
                            }
                        },
                        actions = {
                            Box(modifier = Modifier.guideTarget(GuideTargets.TOP_SYNC_STATUS)) {
                                SyncStatusTopBarButton(
                                    syncState = driveStatus.syncState,
                                    hasRemotePendingChanges = driveStatus.hasRemotePendingChanges,
                                    onClick = { showSyncStatusDialog = true }
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (isOnReviewerRoute) {
                                        reviewerGoPreviousAction?.invoke()
                                    } else {
                                        vm.undo()
                                    }
                                },
                                enabled = if (isOnReviewerRoute) {
                                    reviewerCanGoPrevious && reviewerGoPreviousAction != null
                                } else {
                                    canUndo
                                },
                                modifier = Modifier.guideTarget(GuideTargets.TOP_UNDO)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.Undo,
                                    contentDescription = if (isOnReviewerRoute) "Reverse to Previous Card" else "Undo"
                                )
                            }
                            IconButton(
                                onClick = vm::redo,
                                enabled = canRedo,
                                modifier = Modifier.guideTarget(GuideTargets.TOP_REDO)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
                            }
                            IconButton(
                                onClick = { navController.navigate(RushRoutes.SEARCH) },
                                modifier = Modifier.guideTarget(GuideTargets.TOP_SEARCH)
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = "Search")
                            }
                        }
                    )
                    activeMoveSession?.let { session ->
                        InteractiveMoveTopBanner(
                            session = session,
                            isExecutingMove = isExecutingMove,
                            onOpenQuickJump = { showQuickJumpSheet = true },
                            onCancel = vm::cancelMoveSession
                        )
                    }
                }
            },
            bottomBar = {
                activeMoveSession?.let { session ->
                    InteractiveMoveBottomBar(
                        session = session,
                        currentLocationTitle = currentMoveLocationTitle,
                        validation = currentMoveValidation,
                        isExecutingMove = isExecutingMove,
                        onConfirmMoveHere = { vm.confirmMoveToCurrentLocation() }
                    )
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = RushRoutes.HOME,
                enterTransition = { fadeIn(animationSpec = tween(110)) },
                exitTransition = { fadeOut(animationSpec = tween(110)) },
                popEnterTransition = { fadeIn(animationSpec = tween(110)) },
                popExitTransition = { fadeOut(animationSpec = tween(110)) },
                modifier = Modifier
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) {
                composable(RushRoutes.HOME) {
                    HomeScreen(
                        topLevelDecks = topLevelDecks,
                        favoriteDecks = favoriteDecks,
                        heatmapCounts = heatmapCounts,
                        totalCardsCount = totalCardCount,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onToggleDeckFavorite = vm::toggleDeckFavorite,
                        onRenameDeck = vm::renameDeck,
                        onDeleteDeck = vm::deleteDeck,
                        onNavigateFavorites = { navController.navigate(RushRoutes.FAVORITES) },
                        onNavigateStats = { navController.navigate(RushRoutes.HISTORY) },
                        onNavigateImport = { navController.navigate(RushRoutes.IMPORT) },
                        onNavigateCreate = { navController.navigate(RushRoutes.CREATE) },
                        onNavigateExport = { navController.navigate(RushRoutes.EXPORT) },
                        onReorderDecks = vm::reorderDecks,
                        allDecks = allDecks,
                        onMoveDecks = vm::moveDecksToParent,
                        isMoveModeActive = isMoveModeActive,
                        blockedDeckIds = blockedDeckIdsInMove,
                        onStartMoveDecks = { vm.startMoveDecks(it, initialBrowsingDeckId = null) },
                        onDeleteDecksBatch = vm::deleteDecksBatch,
                        diagnosticState = homeDiagnosticState,
                        onOpenDiagnostic = {
                            if (!homeDiagnosticState.isDue &&
                                !homeDiagnosticState.hasInProgressSession &&
                                homeDiagnosticState.latestCompletedAssessmentId != null
                            ) {
                                navController.navigate(
                                    RushRoutes.diagnosticResults(homeDiagnosticState.latestCompletedAssessmentId)
                                ) { launchSingleTop = true }
                            } else {
                                navController.navigate(RushRoutes.DIAGNOSTIC_INTRO) { launchSingleTop = true }
                            }
                        }
                    )
                }
                composable(RushRoutes.ALL_DECKS) {
                    val recentlyAddedCards by vm.recentlyAddedCards.collectAsState()
                    AllDecksScreen(
                        decks = allDecks,
                        categories = categories,
                        recentlyAddedCards = recentlyAddedCards,
                        onCreateDeck = { title, desc, catId -> vm.createDeck(title, desc, catId) },
                        onCreateDeckCategorized = { title, desc, catId, progId, courseId, topicId ->
                            vm.createDeck(
                                title = title,
                                description = desc,
                                categoryId = catId,
                                programCategoryId = progId,
                                courseCategoryId = courseId,
                                topicCategoryId = topicId
                            )
                        },
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { id ->
                            val item = allDecks.firstOrNull { it.deck.id == id }
                            if (item?.deck?.isMainDeck == true) {
                                navController.navigate(RushRoutes.reviewMainDeck(id))
                            } else {
                                navController.navigate(RushRoutes.reviewer(id))
                            }
                        },
                        onToggleFavorite = vm::toggleDeckFavorite,
                        isMoveModeActive = isMoveModeActive,
                        blockedDeckIds = blockedDeckIdsInMove,
                        onStartMoveDecks = { vm.startMoveDecks(it, initialBrowsingDeckId = null) },
                        onStartMoveCards = { ids, src -> vm.startMoveCards(ids, src, initialBrowsingDeckId = null) },
                        onMoveCardsToDeck = vm::moveCardsToDeck,
                        onDeleteCards = vm::softDeleteCards,
                        onDeleteDecksBatch = vm::deleteDecksBatch
                    )
                }
                composable(RushRoutes.CATEGORIES) {
                    var selectedCatId by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(categories, selectedCatId) {
                        if (selectedCatId != null && categories.none { it.id == selectedCatId }) {
                            selectedCatId = null
                        }
                    }
                    val catDecks by remember(selectedCatId) {
                        selectedCatId?.let { vm.observeDecksByCategory(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
                    }.collectAsState(initial = emptyList())
                    CategoriesScreen(
                        categories = categories,
                        selectedCategoryDecks = catDecks,
                        selectedCategoryId = selectedCatId,
                        onSelectCategory = { selectedCatId = it },
                        onCreateCategory = { name -> vm.createCategory(name) },
                        onCreateCategoryWithLevel = { name, parentId, level ->
                            vm.createCategory(name, parentId, level)
                        },
                        onRenameCategory = vm::renameCategory,
                        onDeleteCategory = vm::deleteCategory,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
                        onToggleFavorite = vm::toggleDeckFavorite,
                        isMoveModeActive = isMoveModeActive,
                        blockedDeckIds = blockedDeckIdsInMove,
                        onStartMoveDecks = { vm.startMoveDecks(it, initialBrowsingDeckId = null) },
                        onDeleteDecksBatch = vm::deleteDecksBatch
                    )
                }
                composable(RushRoutes.FAVORITES) {
                    FavoritesScreen(
                        favoriteDecks = favoriteDecks,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onToggleDeckFavorite = vm::toggleDeckFavorite,
                        isMoveModeActive = isMoveModeActive,
                        blockedDeckIds = blockedDeckIdsInMove,
                        onStartMoveDecks = { vm.startMoveDecks(it, initialBrowsingDeckId = null) },
                        onDeleteDecksBatch = vm::deleteDecksBatch
                    )
                }
                composable(RushRoutes.RECENTLY_STUDIED) {
                    val recentDecks by vm.recentlyStudied.collectAsState()
                    val activityLogs by vm.activityLogs.collectAsState()
                    RecentlyStudiedScreen(
                        recentDecks = recentDecks,
                        activityLogs = activityLogs,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
                        onToggleFavorite = vm::toggleDeckFavorite,
                        onClearActivity = vm::clearStudyActivity,
                        isMoveModeActive = isMoveModeActive,
                        blockedDeckIds = blockedDeckIdsInMove,
                        onStartMoveDecks = { vm.startMoveDecks(it, initialBrowsingDeckId = null) }
                    )
                }
                composable(RushRoutes.HISTORY) {
                    val history by vm.recentHistory.collectAsState()
                    val analyticsDashboard by vm.analyticsDashboard.collectAsState()
                    val selectedDeckAnalytics by vm.selectedDeckAnalytics.collectAsState()
                    val totalReviews by vm.totalReviews.collectAsState()
                    val knownReviews by vm.knownReviews.collectAsState()
                    LearningHistoryScreen(
                        history = history,
                        dashboard = analyticsDashboard,
                        selectedDetail = selectedDeckAnalytics,
                        categories = categories,
                        onRequestRefreshDashboard = { vm.refreshAnalyticsDashboardIfNeeded() },
                        onSelectDeckForDetail = vm::loadDeckDetailAnalytics,
                        heatmapCounts = heatmapCounts,
                        totalCardsCount = totalCardCount,
                        totalReviews = totalReviews,
                        knownReviews = knownReviews,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) }
                    )
                }
                composable(RushRoutes.IMPORT) {
                    val isImporting by vm.isImporting.collectAsState()
                    val quizletWebViewRequest by vm.quizletWebViewRequest.collectAsState()
                    val quizletFolderWebViewRequest by vm.quizletFolderWebViewRequest.collectAsState()
                    val quizletFolderState by vm.quizletFolderState.collectAsState()
                    val quizletBulkState by vm.quizletBulkState.collectAsState()
                    val bulkRawText by vm.bulkRawText.collectAsState()
                    val bulkParseResult by vm.bulkParseResult.collectAsState()
                    val pendingApkgImport by vm.pendingApkgImport.collectAsState()
                    val apkgImportSummary by vm.apkgImportSummary.collectAsState()
                    val importDuplicateReview by vm.importDuplicateReview.collectAsState()
                    ImportScreen(
                        isImporting = isImporting,
                        allDecks = allDecks,
                        categories = categories,
                        quizletWebViewRequest = quizletWebViewRequest,
                        quizletFolderWebViewRequest = quizletFolderWebViewRequest,
                        quizletFolderState = quizletFolderState,
                        quizletBulkState = quizletBulkState,
                        bulkRawText = bulkRawText,
                        bulkParseResult = bulkParseResult,
                        pendingApkgImport = pendingApkgImport,
                        apkgImportSummary = apkgImportSummary,
                        importDuplicateReview = importDuplicateReview,
                        onSetImportDuplicateKeep = vm::setImportDuplicateKeep,
                        onConfirmDuplicateImportReview = vm::confirmDuplicateImportReview,
                        onCancelDuplicateImportReview = vm::cancelDuplicateImportReview,
                        onToggleApkgDuplicate = vm::toggleApkgDuplicate,
                        onConfirmApkgImport = vm::confirmApkgImport,
                        onCancelApkgImport = vm::cancelApkgImport,
                        onDismissApkgSummary = vm::dismissApkgSummary,
                        onImportQuizletUrl = { url, customTitle ->
                            vm.importQuizletUrl(url, customTitle) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onQuizletWebViewExtracted = { payload, customTitle ->
                            vm.onQuizletWebViewExtracted(payload, customTitle) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onDismissQuizletWebView = vm::dismissQuizletWebView,
                        onValidateQuizletLinks = vm::validateQuizletLinks,
                        onToggleQuizletDraftSelected = vm::toggleQuizletDraftSelected,
                        onRenameQuizletDraft = vm::renameQuizletDraft,
                        onSetQuizletBulkDestination = vm::setQuizletBulkDestination,
                        onStartQuizletBulkImport = vm::startQuizletBulkImport,
                        onClearQuizletBulk = vm::clearQuizletBulkState,
                        onOpenQuizletWebViewForBlockedLink = vm::openQuizletWebViewForBlockedLink,
                        onOpenDeck = { deckId -> navController.navigate(RushRoutes.deckDetail(deckId)) },
                        onPickAnyFile = { importFileLauncher.launch(arrayOf("*/*")) },
                        onParseBulkText = { text, fmt, sep, fCol, bCol, nCol, header ->
                            vm.parseBulkText(text, null, fmt, sep, fCol, bCol, nCol, header)
                        },
                        onConfirmBulkImport = { targetId, newTitle, catId, skipDup ->
                            vm.confirmBulkImport(targetId, newTitle, catId, skipDup) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onToggleBulkDuplicate = vm::setBulkDuplicateKeep,
                        onClearBulkPreview = vm::clearBulkPreview,
                        onLoadQuizletFolder = vm::loadQuizletFolder,
                        onQuizletFolderWebViewExtracted = vm::onQuizletFolderWebViewExtracted,
                        onDismissQuizletFolderWebView = vm::dismissQuizletFolderWebView,
                        onUpdateQuizletFolderTitle = vm::updateQuizletFolderTitle,
                        onToggleQuizletFolderSetSelected = vm::toggleQuizletFolderSetSelected,
                        onSelectAllQuizletFolderSets = vm::selectAllQuizletFolderSets,
                        onStartQuizletFolderImport = vm::startQuizletFolderImport,
                        onClearQuizletFolder = vm::clearQuizletFolderState
                    )
                }
                composable(RushRoutes.CREATE) {
                    CreateScreen(
                        allDecks = allDecks,
                        categories = categories,
                        onCreateDeck = { title, desc, catId, parentId, isMain ->
                            vm.createDeckAndOpen(title, desc, catId, parentId, isMain) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onCreateCategory = { name -> vm.createCategory(name) },
                        onCreateDeckCategorized = { title, desc, catId, parentId, isMain, progId, courseId, topicId ->
                            vm.createDeckAndOpen(
                                title = title,
                                description = desc,
                                categoryId = catId,
                                parentDeckId = parentId,
                                isMainDeck = isMain,
                                programCategoryId = progId,
                                courseCategoryId = courseId,
                                topicCategoryId = topicId
                            ) { deckId ->
                                navController.navigate(RushRoutes.deckDetail(deckId))
                            }
                        },
                        onCreateCategoryWithLevel = { name, parentId, level ->
                            vm.createCategory(name, parentId, level)
                        }
                    )
                }
                composable(RushRoutes.EXPORT) {
                    ExportScreen(
                        allDecks = topLevelDecks,
                        onTriggerExport = { format, deckIds, fileName, includeProgress ->
                            pendingExportFormat = format
                            pendingExportDeckIds = deckIds
                            pendingExportIncludeProgress = includeProgress
                            exportDocumentLauncher.launch(fileName)
                        }
                    )
                }
                composable(RushRoutes.TRASH) {
                    val deletedDecks by vm.deletedDecks.collectAsState()
                    val deletedCards by vm.deletedCards.collectAsState()
                    val deletedCategories by vm.deletedCategories.collectAsState()
                    TrashScreen(
                        deletedDecks = deletedDecks,
                        deletedCards = deletedCards,
                        deletedCategories = deletedCategories,
                        onRestoreDeck = vm::restoreDeck,
                        onRestoreCard = vm::restoreCard,
                        onRestoreCategory = vm::restoreCategory,
                        onPermanentDeleteDeck = vm::permanentlyDeleteDeck,
                        onPermanentDeleteCard = vm::permanentlyDeleteCard,
                        onPermanentDeleteCategory = vm::permanentlyDeleteCategory,
                        onEmptyTrash = vm::emptyTrash
                    )
                }
                composable(RushRoutes.SETTINGS) {
                    val completedGuideIds by vm.completedGuideIds.collectAsState()
                    SettingsScreen(
                        themeMode = themeMode,
                        onSetThemeMode = vm::setThemeMode,
                        textScale = textScale,
                        onSetTextScale = vm::setTextScale,
                        driveStatus = driveStatus,
                        onConnectDriveFolder = vm::connectGoogleDriveFolder,
                        onDisconnectDriveFolder = vm::disconnectGoogleDriveFolder,
                        onBackupNow = vm::backupToGoogleDriveNow,
                        onRefreshDriveBackups = vm::refreshGoogleDriveBackups,
                        onToggleAutoSync = vm::setGoogleDriveAutoSync,
                        onRestoreDriveFile = vm::prepareGoogleDriveRestore,
                        onMassImportDriveFiles = vm::massImportFromGoogleDrive,
                        onConfirmRestoreConflict = vm::confirmGoogleDriveRestore,
                        onCancelRestoreConflict = vm::cancelGoogleDriveRestore,
                        completedGuideIds = completedGuideIds,
                        onStartGuide = guideController::startGuide,
                        onResetGuideProgress = vm::resetGuideProgress
                    )
                }
                composable(RushRoutes.SEARCH) {
                    val searchQuery by vm.searchQuery.collectAsState()
                    val searchResults by vm.searchResults.collectAsState()
                    SearchScreen(
                        query = searchQuery,
                        results = searchResults,
                        onQueryChange = vm::updateSearchQuery,
                        onOpenDeck = { navController.navigate(RushRoutes.deckDetail(it)) },
                        onStudyDeck = { navController.navigate(RushRoutes.reviewer(it)) },
                        onToggleDeckFavorite = vm::toggleDeckFavorite,
                        isMoveModeActive = isMoveModeActive,
                        blockedDeckIds = blockedDeckIdsInMove,
                        onStartMoveDecks = { vm.startMoveDecks(it, initialBrowsingDeckId = null) }
                    )
                }
                composable(RushRoutes.DECK_DETAIL) { entry ->
                    val deckId = entry.arguments?.getString("deckId") ?: return@composable
                    val deck by remember(deckId) { vm.observeDeck(deckId) }.collectAsState(initial = null)
                    LaunchedEffect(deckId, deck?.isMainDeck) {
                        val loadedDeck = deck
                        if (loadedDeck != null && !loadedDeck.isMainDeck) {
                            vm.ensureDeckCardsLoaded(deckId)
                        }
                    }
                    val subdecks by remember(deckId) { vm.observeSubdecks(deckId) }.collectAsState(initial = emptyList())
                    val deckCardsState by vm.activeDeckCards.collectAsState()
                    val scopedCardsState = if (deckCardsState.deckId == deckId) deckCardsState else null
                    val modeStats by remember(deckId) { vm.observeDeckModeStats(deckId) }.collectAsState(initial = com.rush.flashcards.domain.DeckModeStats())
                    val notesCount by remember(deckId) { vm.observeDeckNoteCount(deckId) }.collectAsState(initial = 0)
                    DeckDetailScreen(
                        deck = deck,
                        subdecks = subdecks,
                        cards = scopedCardsState?.cards ?: emptyList(),
                        allDecks = allDecks,
                        modeStats = modeStats,
                        totalCardCount = scopedCardsState?.totalCount ?: 0,
                        isInitialLoadingCards = deck?.isMainDeck == false && (scopedCardsState?.isInitialLoading ?: true),
                        isLoadingMoreCards = scopedCardsState?.isLoadingMore ?: false,
                        hasMoreCards = scopedCardsState?.hasMore ?: false,
                        onLoadMoreCards = { vm.loadMoreDeckCards(deckId) },
                        onLoadAllCardIds = { vm.getAllCardIdsInDeck(deckId) },
                        categories = categories,
                        imagesByCard = scopedCardsState?.imagesByCard ?: emptyMap(),
                        imageFileProvider = vm::getImageFile,
                        onNavigateHome = {
                            navController.popBackStack(RushRoutes.HOME, inclusive = false)
                        },
                        onStudyRecall = { cardFilter ->
                            navController.navigate(RushRoutes.reviewMainDeck(deckId, cardFilter))
                        },
                        onStudyCram = { filters, cardFilter ->
                            val filterArg = if (filters.isEmpty()) "ALL" else filters.joinToString(",") { it.name }
                            navController.navigate(RushRoutes.reviewCram(deckId, filterArg, cardFilter))
                        },
                        onCheckUnfinishedMcqCram = { filters ->
                            vm.getUnfinishedMcqCramSession(deckId, filters)
                        },
                        onCheckUnfinishedCram = { filters, cf ->
                            vm.getUnfinishedCramSession(deckId, filters, cf)
                        },
                        onStudyCramWithReset = { filters, cardFilter, reset ->
                            val filterArg = if (filters.isEmpty()) "ALL" else filters.joinToString(",") { it.name }
                            navController.navigate(RushRoutes.reviewCram(deckId, filterArg, cardFilter, reset = reset))
                        },
                        onOpenSubdeck = { subId -> navController.navigate(RushRoutes.deckDetail(subId)) },
                        onStudySubdeck = { subId -> navController.navigate(RushRoutes.reviewMainDeck(subId)) },
                        onCreateSubdeck = { subTitle, subDesc ->
                            vm.createDeck(
                                title = subTitle,
                                description = subDesc,
                                categoryId = deck?.categoryId,
                                parentDeckId = deckId,
                                isMainDeck = false,
                                programCategoryId = deck?.programCategoryId,
                                courseCategoryId = deck?.courseCategoryId,
                                topicCategoryId = deck?.topicCategoryId
                            )
                        },
                        onMoveSubdeck = vm::moveSubdeck,
                        onToggleDeckFavorite = vm::toggleDeckFavorite,
                        onAddCardWithImages = { f, b, n, fUris, bUris, cType, manual, mcq ->
                            vm.addCardWithImages(deckId, f, b, n, fUris, bUris, cType, manual, mcq)
                        },
                        onAutoSaveCard = vm::updateCardContent,
                        onAttachImageToCard = vm::attachImageToCard,
                        onRemoveCardImage = vm::removeCardImage,
                        onDuplicateCard = vm::duplicateCard,
                        onDeleteCard = vm::deleteCard,
                        onRenameDeck = vm::renameDeck,
                        onAssignCategory = { vm.assignDeckCategory(deckId, it) },
                        onAssignCategorization = { progId, courseId, topicId ->
                            vm.assignDeckCategorization(deckId, progId, courseId, topicId)
                        },
                        onCreateCategory = { name -> vm.createCategory(name) },
                        onCreateCategoryWithLevel = { name, parentId, level ->
                            vm.createCategory(name, parentId, level)
                        },
                        onExportDeckFormat = { fmt, suggestedName, includeProgress ->
                            pendingExportFormat = fmt
                            pendingExportDeckIds = setOf(deckId)
                            pendingExportIncludeProgress = includeProgress
                            exportDocumentLauncher.launch(suggestedName)
                        },
                        onDeleteDeck = { targetId, isCurrent ->
                            vm.deleteDeck(targetId)
                            if (isCurrent) navController.popBackStack()
                        },
                        onReorderSubdecks = vm::reorderDecks,
                        onSwapCardImages = vm::swapCardImages,
                        onBulkSwapCards = vm::swapCardsFrontAndBack,
                        onBulkSwapDeckTree = vm::swapDeckTreeFrontAndBack,
                        onMoveDecksBatch = vm::moveDecksToParent,
                        onDeleteDecksBatch = vm::deleteDecksBatch,
                        onMoveCardsBatch = vm::moveCardsToDeck,
                        isMoveModeActive = isMoveModeActive,
                        blockedDeckIds = blockedDeckIdsInMove,
                        onStartMoveDecks = { vm.startMoveDecks(it, initialBrowsingDeckId = deckId) },
                        onStartMoveCards = { ids, src -> vm.startMoveCards(ids, src, initialBrowsingDeckId = deckId) },
                        onDeleteCardsBatch = vm::deleteCardsBatch,
                        notesCount = notesCount,
                        onOpenNotes = {
                            navController.navigate(RushRoutes.deckNotes(deckId)) {
                                launchSingleTop = true
                            }
                        }
                    )
                }
                composable(
                    route = RushRoutes.DECK_NOTES,
                    arguments = listOf(
                        navArgument("deckId") { type = NavType.StringType }
                    )
                ) { entry ->
                    val deckId = entry.arguments?.getString("deckId") ?: return@composable
                    val deck by remember(deckId) { vm.observeDeck(deckId) }.collectAsState(initial = null)
                    val deckNotes by remember(deckId) { vm.observeDeckNotes(deckId) }.collectAsState(initial = emptyList())
                    DeckNotesScreen(
                        deckTitle = deck?.title ?: "Deck",
                        notes = deckNotes,
                        noteFileProvider = vm::getNoteAttachmentFile,
                        onNavigateBack = { navController.popBackStack() },
                        onCreateBlankNote = { title, onCreated ->
                            vm.createBlankNote(deckId, title, onCreated)
                        },
                        onSaveNote = vm::saveNoteDocument,
                        onRenameNote = vm::renameNote,
                        onDeleteNote = vm::deleteNote,
                        onAddImageFromUri = vm::createImageBlockFromUri,
                        onAddDocumentFromUri = vm::createDocumentBlockFromUri,
                        onPasteBitmapImage = vm::createImageBlockFromBitmap
                    )
                }
                composable(
                    route = RushRoutes.REVIEWER,
                    arguments = listOf(
                        navArgument("deckId") { type = NavType.StringType },
                        navArgument("cardType") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    val deckId = entry.arguments?.getString("deckId") ?: return@composable
                    val cardFilter = parseStudyCardFilter(entry.arguments?.getString("cardType"))
                    val timerPreferences by vm.timerPreferences.collectAsState()
                    var refreshTick by remember { mutableIntStateOf(0) }
                    val queueResult by produceState<Pair<List<CardEntity>, Long?>?>(
                        initialValue = null,
                        key1 = deckId,
                        key2 = cardFilter,
                        key3 = refreshTick
                    ) {
                        value = vm.loadCombinedMainDeckQueueWithNextDue(deckId, cardFilter)
                    }
                    if (queueResult == null) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            CircularProgressIndicator()
                        }
                    } else {
                        val imagesByCard by produceState<Map<String, List<com.rush.flashcards.data.local.entity.CardImageEntity>>>(
                            initialValue = emptyMap(),
                            key1 = queueResult
                        ) {
                            value = vm.loadImagesForCards(queueResult!!.first)
                        }
                        ReviewerScreen(
                            cards = queueResult!!.first,
                            mode = StudyMode.RECALL,
                            nextDueAtMs = queueResult!!.second,
                            onRefreshDue = { refreshTick++ },
                            imagesByCard = imagesByCard,
                            imageFileProvider = vm::getImageFile,
                            previewProvider = vm::previewIntervals,
                            timerPreferences = timerPreferences,
                            onToggleTimer = vm::setTimerEnabled,
                            onSelectTimerDuration = vm::setTimerDurationSec,
                            onResetTimerDuration = vm::resetTimerDuration,
                            onRecordReview = vm::recordReview,
                            onRecordOrReplaceReview = vm::recordOrReplaceReview,
                            onRecordCramPractice = { c -> vm.recordCramPractice(c.id) },
                            onRegisterPreviousActionWithOwner = { owner, canPrev, action ->
                                reviewerPreviousOwner = owner
                                reviewerCanGoPrevious = canPrev
                                reviewerGoPreviousAction = action
                            },
                            onClearPreviousActionWithOwner = { owner ->
                                if (reviewerPreviousOwner == owner) {
                                    reviewerPreviousOwner = null
                                    reviewerCanGoPrevious = false
                                    reviewerGoPreviousAction = null
                                }
                            },
                            onFinish = { navController.popBackStack() }
                        )
                    }
                }
                composable(
                    route = RushRoutes.REVIEW_MAIN_DECK,
                    arguments = listOf(
                        navArgument("deckId") { type = NavType.StringType },
                        navArgument("cardType") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    val mainDeckId = entry.arguments?.getString("deckId") ?: return@composable
                    val cardFilter = parseStudyCardFilter(entry.arguments?.getString("cardType"))
                    val timerPreferences by vm.timerPreferences.collectAsState()
                    var refreshTick by remember { mutableIntStateOf(0) }
                    val queueResult by produceState<Pair<List<CardEntity>, Long?>?>(
                        initialValue = null,
                        key1 = mainDeckId,
                        key2 = cardFilter,
                        key3 = refreshTick
                    ) {
                        value = vm.loadCombinedMainDeckQueueWithNextDue(mainDeckId, cardFilter)
                    }
                    if (queueResult == null) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            CircularProgressIndicator()
                        }
                    } else {
                        val imagesByCard by produceState<Map<String, List<com.rush.flashcards.data.local.entity.CardImageEntity>>>(
                            initialValue = emptyMap(),
                            key1 = queueResult
                        ) {
                            value = vm.loadImagesForCards(queueResult!!.first)
                        }
                        ReviewerScreen(
                            cards = queueResult!!.first,
                            mode = StudyMode.RECALL,
                            nextDueAtMs = queueResult!!.second,
                            onRefreshDue = { refreshTick++ },
                            imagesByCard = imagesByCard,
                            imageFileProvider = vm::getImageFile,
                            previewProvider = vm::previewIntervals,
                            timerPreferences = timerPreferences,
                            onToggleTimer = vm::setTimerEnabled,
                            onSelectTimerDuration = vm::setTimerDurationSec,
                            onResetTimerDuration = vm::resetTimerDuration,
                            onRecordReview = vm::recordReview,
                            onRecordOrReplaceReview = vm::recordOrReplaceReview,
                            onRecordCramPractice = { c -> vm.recordCramPractice(c.id) },
                            onRegisterPreviousActionWithOwner = { owner, canPrev, action ->
                                reviewerPreviousOwner = owner
                                reviewerCanGoPrevious = canPrev
                                reviewerGoPreviousAction = action
                            },
                            onClearPreviousActionWithOwner = { owner ->
                                if (reviewerPreviousOwner == owner) {
                                    reviewerPreviousOwner = null
                                    reviewerCanGoPrevious = false
                                    reviewerGoPreviousAction = null
                                }
                            },
                            onFinish = { navController.popBackStack() }
                        )
                    }
                }
                composable(
                    route = RushRoutes.REVIEW_CRAM,
                    arguments = listOf(
                        navArgument("deckId") { type = NavType.StringType },
                        navArgument("filter") { type = NavType.StringType },
                        navArgument("cardType") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument("reset") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = "false"
                        }
                    )
                ) { entry ->
                    val deckId = entry.arguments?.getString("deckId") ?: return@composable
                    val filterStr = entry.arguments?.getString("filter") ?: "ALL"
                    val cardFilter = parseStudyCardFilter(entry.arguments?.getString("cardType"))
                    val resetRequested = entry.arguments?.getString("reset")?.equals("true", ignoreCase = true) == true
                    val filterSet = CramSessionEngine.parseDifficultyFilterArg(filterStr)

                    val cramState by vm.activeMcqCramSession.collectAsState()
                    val timerPreferences by vm.timerPreferences.collectAsState()
                    val expectedFilterKey = CramSessionEngine.canonicalDifficultyFilterKey(filterSet)
                    val expectedCardFilterKey = CramSessionEngine.canonicalCardFilterKey(cardFilter)
                    var consumedInitialReset by rememberSaveable(deckId, filterStr, expectedCardFilterKey, resetRequested) {
                        mutableStateOf(false)
                    }
                    LaunchedEffect(deckId, filterStr, expectedCardFilterKey, resetRequested) {
                        val shouldReset = resetRequested && !consumedInitialReset
                        consumedInitialReset = true
                        vm.loadCramSession(deckId, filterSet, cardFilter, resetExisting = shouldReset)
                    }
                    val matchesCurrentRoute = cramState.deckId == deckId &&
                        cramState.difficultyFilterKey == expectedFilterKey &&
                        cramState.cardFilterKey == expectedCardFilterKey
                    if (!matchesCurrentRoute || cramState.isLoading || cramState.session == null) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            CircularProgressIndicator()
                        }
                    } else {
                        ReviewerScreen(
                            cards = cramState.orderedCards,
                            mode = StudyMode.CRAM,
                            imagesByCard = cramState.imagesByCard,
                            imageFileProvider = vm::getImageFile,
                            previewProvider = vm::previewIntervals,
                            timerPreferences = timerPreferences,
                            onToggleTimer = vm::setTimerEnabled,
                            onSelectTimerDuration = vm::setTimerDurationSec,
                            onResetTimerDuration = vm::resetTimerDuration,
                            onRecordReview = vm::recordReview,
                            onRecordCramPractice = { c -> vm.recordCramPractice(c.id) },
                            cramSessionState = cramState,
                            onSelectCramChoice = { sId, cId, idx, choice ->
                                vm.selectMcqCramChoice(sId, cId, idx, choice)
                            },
                            onSelectCramChoiceScored = { sId, cId, idx, choice, autoEval ->
                                vm.selectMcqCramChoice(sId, cId, idx, choice, autoEval)
                            },
                            onRevealCramRationale = { sId, cId, idx ->
                                vm.revealMcqCramRationale(sId, cId, idx)
                            },
                            onEvaluateCramQuestion = { sId, cId, idx, eval ->
                                vm.evaluateMcqCramQuestion(sId, cId, idx, eval)
                            },
                            onMarkCramQuestionSkipped = { sId, cId, idx ->
                                vm.markCramQuestionSkipped(sId, cId, idx)
                            },
                            onChangeCramIndex = { sId, nextIdx ->
                                vm.setMcqCramCurrentIndex(sId, nextIdx)
                            },
                            onShuffleCramQueue = { sId, fromIdx ->
                                vm.shuffleRemainingMcqCramQueue(sId, fromIdx)
                            },
                            onCompleteCramSession = { sId ->
                                vm.completeMcqCramSession(sId)
                            },
                            onRestartCramSession = {
                                vm.loadCramSession(deckId, filterSet, cardFilter, resetExisting = true)
                            },
                            onRegisterPreviousActionWithOwner = { owner, canPrev, action ->
                                reviewerPreviousOwner = owner
                                reviewerCanGoPrevious = canPrev
                                reviewerGoPreviousAction = action
                            },
                            onClearPreviousActionWithOwner = { owner ->
                                if (reviewerPreviousOwner == owner) {
                                    reviewerPreviousOwner = null
                                    reviewerCanGoPrevious = false
                                    reviewerGoPreviousAction = null
                                }
                            },
                            onFinish = { navController.popBackStack() }
                        )
                    }
                }
                composable(RushRoutes.DIAGNOSTIC_INTRO) {
                    val diagnosticPoolPreview by vm.diagnosticPoolPreview.collectAsState()
                    val completedDiagnostics by vm.completedDiagnostics.collectAsState()
                    val activeDiagnosticSession by vm.activeDiagnosticSession.collectAsState()
                    DiagnosticIntroScreen(
                        homeState = homeDiagnosticState,
                        poolPreview = diagnosticPoolPreview,
                        completedHistory = completedDiagnostics,
                        isStarting = activeDiagnosticSession.isLoading,
                        onRefreshPreview = vm::refreshDiagnosticPoolPreview,
                        onStartOrResume = {
                            vm.startOrResumeDiagnostic(
                                onStarted = { assessmentId ->
                                    navController.navigate(RushRoutes.diagnosticSession(assessmentId)) {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        },
                        onOpenResults = { assessmentId ->
                            navController.navigate(RushRoutes.diagnosticResults(assessmentId)) {
                                launchSingleTop = true
                            }
                        },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
                composable(
                    route = RushRoutes.DIAGNOSTIC_SESSION,
                    arguments = listOf(
                        navArgument("assessmentId") { type = NavType.StringType }
                    )
                ) { entry ->
                    val assessmentId = entry.arguments?.getString("assessmentId") ?: return@composable
                    val activeDiagnosticSession by vm.activeDiagnosticSession.collectAsState()
                    val navigateToResults: (String) -> Unit = { completedId ->
                        navController.navigate(RushRoutes.diagnosticResults(completedId)) {
                            popUpTo(RushRoutes.DIAGNOSTIC_SESSION) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                    DiagnosticAssessmentScreen(
                        assessmentId = assessmentId,
                        sessionState = activeDiagnosticSession,
                        imageFileProvider = vm::getImageFile,
                        onLoadSession = { id ->
                            vm.loadDiagnosticSession(id, onCompleted = navigateToResults)
                        },
                        onSyncClock = { id ->
                            vm.syncDiagnosticSessionClock(id, onCompleted = navigateToResults)
                        },
                        onSubmitAnswer = { id, qId, choice ->
                            vm.submitDiagnosticAnswer(id, qId, choice, onCompleted = navigateToResults)
                        },
                        onExpireQuestion = { id, qId ->
                            vm.expireDiagnosticQuestion(id, qId, onCompleted = navigateToResults)
                        },
                        onAssessmentCompleted = navigateToResults,
                        onExitSession = { navController.popBackStack() }
                    )
                }
                composable(
                    route = RushRoutes.DIAGNOSTIC_RESULTS,
                    arguments = listOf(
                        navArgument("assessmentId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    val assessmentId = entry.arguments?.getString("assessmentId")
                    val diagnosticResultsReport by vm.diagnosticResultsReport.collectAsState()
                    val isLoadingDiagnosticResults by vm.isLoadingDiagnosticResults.collectAsState()
                    DiagnosticResultsScreen(
                        initialAssessmentId = assessmentId,
                        report = diagnosticResultsReport,
                        isLoading = isLoadingDiagnosticResults,
                        categories = categories,
                        onLoadReport = vm::loadDiagnosticResults,
                        onAssignCategory = vm::assignCategoryFromDiagnostic,
                        onOpenDeck = { deckId ->
                            navController.navigate(RushRoutes.deckDetail(deckId)) {
                                launchSingleTop = true
                            }
                        },
                        onRetakeOrOpenIntro = {
                            navController.navigate(RushRoutes.DIAGNOSTIC_INTRO) {
                                launchSingleTop = true
                            }
                        },
                        onNavigateHome = {
                            navController.popBackStack(RushRoutes.HOME, inclusive = false)
                        }
                    )
                }
            }
        }
    }
    if (guideController.isActive) {
        GuideOverlay(
            controller = guideController,
            modifier = Modifier.fillMaxSize()
        )
    }
    }
    }

    if (showQuickJumpSheet && activeMoveSession != null) {
        QuickJumpDeckSheet(
            searchIndex = destinationSearchIndex,
            blockedDeckIds = blockedDeckIdsInMove,
            onJumpToHome = {
                navController.popBackStack(RushRoutes.HOME, inclusive = false)
                if (navController.currentDestination?.route != RushRoutes.HOME) {
                    navController.navigate(RushRoutes.HOME) { launchSingleTop = true }
                }
            },
            onJumpToDeck = { targetDeckId ->
                navController.navigate(RushRoutes.deckDetail(targetDeckId)) {
                    launchSingleTop = true
                }
            },
            onDismiss = { showQuickJumpSheet = false }
        )
    }

    LaunchedEffect(Unit) {
        vm.checkGoogleDriveForChanges(force = false)
    }

    LaunchedEffect(showSyncStatusDialog) {
        if (showSyncStatusDialog && driveStatus.isConnected) {
            vm.checkGoogleDriveForChanges(force = true)
        }
    }

    if (showSyncStatusDialog) {
        val lastSyncText = driveStatus.lastSyncedAt?.let {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
        } ?: "Never"
        val lastBackupText = driveStatus.lastSuccessfulBackupAt?.let {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
        } ?: "Never"
        val pendingInfo = driveStatus.pendingRemoteChanges
        RushDialog(
            onDismissRequest = { showSyncStatusDialog = false },
            title = {
                Text(
                    if (driveStatus.hasRemotePendingChanges) "Sync Changes Available"
                    else "Sync Status: ${driveStatus.syncState.label}"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(driveStatus.statusText, style = MaterialTheme.typography.bodyMedium)
                    if (driveStatus.hasRemotePendingChanges && pendingInfo != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFD32F2F).copy(alpha = 0.09f),
                            border = BorderStroke(1.dp, Color(0xFFD32F2F).copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = pendingInfo.summaryText.ifBlank { "${pendingInfo.pendingFiles.size} pending file(s) on Google Drive" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFB71C1C)
                                )
                                pendingInfo.pendingFiles.take(3).forEach { file ->
                                    val modifiedText = if (file.modifiedAtMs > 0L) {
                                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(file.modifiedAtMs))
                                    } else ""
                                    Text(
                                        text = if (modifiedText.isNotEmpty()) "• ${file.name} ($modifiedText)" else "• ${file.name}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (pendingInfo.pendingFiles.size > 3) {
                                    Text(
                                        text = "• +${pendingInfo.pendingFiles.size - 3} more file(s)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "Sync merges changes by timestamp while keeping FSRS scheduling and review history intact.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Text("Last Google Drive sync: $lastSyncText", style = MaterialTheme.typography.bodySmall)
                    Text("Last dated backup: $lastBackupText", style = MaterialTheme.typography.bodySmall)
                    if (!driveStatus.isConnected) {
                        Text(
                            "Changes are safely stored locally. Connect a Google Drive folder in Settings to enable automatic cloud sync.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    driveStatus.lastSyncError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                if (driveStatus.isConnected && driveStatus.hasRemotePendingChanges) {
                    Button(
                        onClick = {
                            vm.applyPendingGoogleDriveSync()
                            showSyncStatusDialog = false
                        },
                        enabled = !driveStatus.isSyncing && !driveStatus.isRestoring
                    ) { Text("Sync Changes") }
                } else if (driveStatus.isConnected) {
                    TextButton(
                        onClick = {
                            vm.backupToGoogleDriveNow()
                            showSyncStatusDialog = false
                        },
                        enabled = !driveStatus.isSyncing && !driveStatus.isRestoring
                    ) { Text("Backup Now") }
                } else {
                    TextButton(
                        onClick = {
                            showSyncStatusDialog = false
                            navController.navigate(RushRoutes.SETTINGS) { launchSingleTop = true }
                        }
                    ) { Text("Settings") }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (driveStatus.isConnected) {
                        TextButton(
                            onClick = { vm.checkGoogleDriveForChanges(force = true) },
                            enabled = !driveStatus.isCheckingRemote && !driveStatus.isSyncing && !driveStatus.isRestoring
                        ) { Text(if (driveStatus.isCheckingRemote) "Checking..." else "Check Drive") }
                    }
                    TextButton(onClick = { showSyncStatusDialog = false }) { Text("Close") }
                }
            }
        )
    }

    val pendingSyncConflict = driveStatus.pendingSyncConflict
    if (pendingSyncConflict != null) {
        val dateFmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
        val remoteLabel = when (pendingSyncConflict.remotePlatform) {
            SyncDevicePlatform.WINDOWS -> "Desktop"
            SyncDevicePlatform.ANDROID -> "Other Phone"
            SyncDevicePlatform.UNKNOWN -> "Remote"
        }
        val remoteTime = if (pendingSyncConflict.remoteTimestampMs > 0L) {
            dateFmt.format(Date(pendingSyncConflict.remoteTimestampMs))
        } else "Unknown time"
        val localTime = if (pendingSyncConflict.localTimestampMs > 0L) {
            dateFmt.format(Date(pendingSyncConflict.localTimestampMs))
        } else "Unknown time"
        val newerNote = if (pendingSyncConflict.isRemoteNewer) {
            "The $remoteLabel version appears more recent."
        } else {
            "This device's version appears more recent."
        }
        RushDialog(
            onDismissRequest = { vm.dismissGoogleDriveSyncConflict() },
            icon = {
                Icon(
                    Icons.Rounded.CompareArrows,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Which version of your RUSH data would you like to use?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Both this device and $remoteLabel (${pendingSyncConflict.remoteDeviceName}) modified the same item(s) before syncing. $newerNote",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "This Device · $localTime",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "${pendingSyncConflict.localDeckCount} decks · ${pendingSyncConflict.localCardCount} cards · ${pendingSyncConflict.localReviewCount} reviews",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                "$remoteLabel · $remoteTime",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "${pendingSyncConflict.remoteDeckCount} decks · ${pendingSyncConflict.remoteCardCount} cards · ${pendingSyncConflict.remoteReviewCount} reviews",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (pendingSyncConflict.conflicts.isNotEmpty()) {
                        Text(
                            "${pendingSyncConflict.conflicts.size} conflicting item(s) detected: " +
                                pendingSyncConflict.conflicts.take(3).joinToString(", ") { it.displayLabel } +
                                if (pendingSyncConflict.conflicts.size > 3) "…" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "A recoverable safety backup will be saved in RUSH/Backups before any change is applied.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Button(
                            onClick = { vm.resolveGoogleDriveSyncConflict(SyncResolutionChoice.USE_REMOTE) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Use Desktop Version") }
                        OutlinedButton(
                            onClick = { vm.resolveGoogleDriveSyncConflict(SyncResolutionChoice.KEEP_LOCAL) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Keep This Device's Version") }
                        if (pendingSyncConflict.nonConflictingLocalChanges > 0 || pendingSyncConflict.nonConflictingRemoteChanges > 0) {
                            TextButton(
                                onClick = { vm.resolveGoogleDriveSyncConflict(SyncResolutionChoice.MERGE_NON_CONFLICTING) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Merge Non-Conflicting") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.dismissGoogleDriveSyncConflict() }) { Text("Decide Later") }
            }
        )
    }
}

@Composable
private fun SyncStatusTopBarButton(
    syncState: SyncState,
    hasRemotePendingChanges: Boolean = false,
    onClick: () -> Unit
) {
    val syncRed = Color(0xFFD32F2F)
    val isSyncing = syncState == SyncState.SYNCING
    val isAlerting = hasRemotePendingChanges && !isSyncing
    val (icon, tint) = when {
        isSyncing -> Icons.Rounded.Sync to MaterialTheme.colorScheme.primary
        isAlerting -> Icons.Rounded.Sync to syncRed
        syncState == SyncState.SAVED -> Icons.Rounded.CloudQueue to MaterialTheme.colorScheme.onSurfaceVariant
        syncState == SyncState.SYNCED -> Icons.Rounded.CloudDone to MaterialTheme.colorScheme.primary
        syncState == SyncState.PENDING -> Icons.Rounded.CloudOff to MaterialTheme.colorScheme.tertiary
        syncState == SyncState.ERROR -> Icons.Rounded.ErrorOutline to MaterialTheme.colorScheme.error
        else -> Icons.Rounded.CloudQueue to MaterialTheme.colorScheme.onSurfaceVariant
    }
    IconButton(onClick = onClick) {
        Box(contentAlignment = Alignment.Center) {
            if (isSyncing) {
                val infiniteTransition = rememberInfiniteTransition(label = "sync_spin")
                val angleState = infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1000, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "sync_angle"
                )
                Icon(
                    imageVector = icon,
                    contentDescription = "Sync status: ${syncState.label}",
                    tint = tint,
                    modifier = Modifier.graphicsLayer { rotationZ = angleState.value }
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = if (isAlerting) "Sync status: Remote changes available on Google Drive" else "Sync status: ${syncState.label}",
                    tint = tint
                )
            }
            if (isAlerting) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp)
                        .size(8.dp)
                        .background(syncRed, CircleShape)
                )
            }
        }
    }
}

internal fun parseStudyCardFilter(raw: String?): StudyCardFilter? {
    if (raw.isNullOrBlank()) return null
    return runCatching { StudyCardFilter.valueOf(raw.trim().uppercase()) }.getOrNull()
}
