package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ai.RouteAiService
import com.example.data.repository.RouteRepository
import com.example.firebase.authStateFlow
import com.example.firebase.configureAppCheck
import com.example.firebase.signOutUser
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.Map3DScreen
import com.example.ui.screens.RoutesScreen
import com.example.ui.screens.TrainerScreen
import com.example.ui.state.UiState
import com.example.ui.theme.PressRouteTheme
import com.example.ui.theme.SignalAmber
import com.example.ui.viewmodel.PressRouteViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

const val ROUTE_ROUTES = "routes"
const val ROUTE_MAP_3D = "map_3d"
const val ROUTE_TRAINER = "trainer"

private data class NavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

private val APP_TABS = listOf(
    NavTab(ROUTE_ROUTES, "Routes", Icons.Rounded.ListAlt, "nav_routes_tab"),
    NavTab(ROUTE_MAP_3D, "3D Map", Icons.Rounded.Map, "nav_map_3d_tab"),
    NavTab(ROUTE_TRAINER, "AI Trainer", Icons.Rounded.AutoAwesome, "nav_trainer_tab")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            PressRouteTheme {
                AppNavigation()
            }
        }
    }
}

@Composable
fun AppNavigation() {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            PressRouteShell(
                currentUserId = user.uid,
                userDisplayName = user.displayName ?: user.email ?: "Carrier"
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PressRouteShell(
    currentUserId: String,
    userDisplayName: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: PressRouteViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                PressRouteViewModel(
                    repository = RouteRepository(db),
                    aiService = RouteAiService(),
                    currentUserId = currentUserId,
                    appContext = app.applicationContext
                )
            }
        }
    )

    val routesState by viewModel.routesState.collectAsStateWithLifecycle()
    val stopsState by viewModel.stopsState.collectAsStateWithLifecycle()
    val rulesState by viewModel.rulesState.collectAsStateWithLifecycle()
    val messagesState by viewModel.trainerMessagesState.collectAsStateWithLifecycle()
    val selectedRouteId by viewModel.selectedRouteId.collectAsStateWithLifecycle()
    val selectedStopId by viewModel.selectedStopId.collectAsStateWithLifecycle()
    val stagedPages by viewModel.stagedPages.collectAsStateWithLifecycle()
    val regionHint by viewModel.regionHint.collectAsStateWithLifecycle()
    val aiTaskState by viewModel.aiTaskState.collectAsStateWithLifecycle()
    val trainerBusy by viewModel.trainerBusy.collectAsStateWithLifecycle()
    val gpsEnabled by viewModel.gpsEnabled.collectAsStateWithLifecycle()
    val carrierLocation by viewModel.carrierLocation.collectAsStateWithLifecycle()
    val statusNotice by viewModel.statusNotice.collectAsStateWithLifecycle()
    val selectedVoice by viewModel.selectedVoice.collectAsStateWithLifecycle()
    val autoSpeakReplies by viewModel.autoSpeakReplies.collectAsStateWithLifecycle()
    val ttsLoadingMessageId by viewModel.ttsLoadingMessageId.collectAsStateWithLifecycle()
    val playingMessageId by viewModel.playingMessageId.collectAsStateWithLifecycle()
    val optimizedStreetOverlay by viewModel.optimizedStreetOverlay.collectAsStateWithLifecycle()
    val sheetStreetOverlay by viewModel.sheetStreetOverlay.collectAsStateWithLifecycle()
    val isLoadingStreetOverlay by viewModel.isLoadingStreetOverlay.collectAsStateWithLifecycle()

    val routes = (routesState as? UiState.Success)?.data ?: emptyList()
    LaunchedEffect(routes) {
        viewModel.ensureRouteSelected(routes)
    }

    val activeRoute = routes.firstOrNull { it.id == selectedRouteId } ?: routes.firstOrNull()
    val stops = (stopsState as? UiState.Success)?.data ?: emptyList()
    val rules = (rulesState as? UiState.Success)?.data ?: emptyList()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusNotice) {
        val msg = statusNotice
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusNotice()
        }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_ROUTES

    fun navigateToTab(route: String) {
        if (navController.currentDestination?.route == route) return
        navController.navigate(route) {
            popUpTo(ROUTE_ROUTES) {
                inclusive = false
            }
            launchSingleTop = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "PressRoute",
                            style = MaterialTheme.typography.titleLarge,
                            color = SignalAmber
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                viewModel.stopLiveGps()
                                signOutUser(credentialManager, scope)
                            },
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = "Sign out ($userDisplayName)"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        APP_TABS.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateToTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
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
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        APP_TABS.forEach { tab ->
                            NavigationRailItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateToTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_ROUTES,
                        enterTransition = { EnterTransition.None },
                        exitTransition = { ExitTransition.None },
                        popEnterTransition = { EnterTransition.None },
                        popExitTransition = { ExitTransition.None }
                    ) {
                        composable(ROUTE_ROUTES) {
                            RoutesScreen(
                                routesState = routesState,
                                stopsState = stopsState,
                                selectedRouteId = selectedRouteId,
                                stagedPages = stagedPages,
                                regionHint = regionHint,
                                aiTaskState = aiTaskState,
                                ruleCount = rules.size,
                                onRegionHintChange = viewModel::updateRegionHint,
                                onImportPhotos = { uris -> viewModel.importPhotoUris(uris, append = false) },
                                onAddMorePhotos = { uris -> viewModel.importPhotoUris(uris, append = true) },
                                onImportPdf = viewModel::importPdfUri,
                                onClearStaged = viewModel::clearStagedPages,
                                onRotateStagedPage = viewModel::rotateStagedPage,
                                onRotateAllStaged = viewModel::rotateAllStagedPages,
                                onDecodeStaged = {
                                    viewModel.decodeStagedRoute(
                                        onRouteCreated = { navigateToTab(ROUTE_MAP_3D) }
                                    )
                                },
                                onCancelDecode = viewModel::cancelDecodeAndOptimize,
                                onSelectRoute = viewModel::selectRoute,
                                onDeleteRoute = viewModel::deleteRoute,
                                onOptimizeRoute = viewModel::optimizeActiveRoute,
                                onSwitchOptimizationMode = viewModel::switchOptimizationMode,
                                onToggleStopCompleted = viewModel::toggleStopCompleted,
                                onOpenMapForStop = { stopId ->
                                    if (stopId != null) viewModel.selectStop(stopId)
                                    navigateToTab(ROUTE_MAP_3D)
                                },
                                onOpenTrainer = { navigateToTab(ROUTE_TRAINER) }
                            )
                        }
                        composable(ROUTE_MAP_3D) {
                            Map3DScreen(
                                activeRoute = activeRoute,
                                stops = stops,
                                selectedStopId = selectedStopId,
                                gpsEnabled = gpsEnabled,
                                carrierLocation = carrierLocation,
                                optimizedStreetOverlay = optimizedStreetOverlay,
                                sheetStreetOverlay = sheetStreetOverlay,
                                isLoadingStreetOverlay = isLoadingStreetOverlay,
                                onSelectStop = viewModel::selectStop,
                                onSwitchOptimizationMode = viewModel::switchOptimizationMode,
                                onToggleStopCompleted = viewModel::toggleStopCompleted,
                                onEnableGps = viewModel::startLiveGps,
                                onDisableGps = viewModel::stopLiveGps,
                                onRealignMapPins = viewModel::realignStopsToMap,
                                onRequestStreetRoute = viewModel::ensureStreetRouteOverlay,
                                onGoToRoutes = { navigateToTab(ROUTE_ROUTES) }
                            )
                        }
                        composable(ROUTE_TRAINER) {
                            TrainerScreen(
                                rulesState = rulesState,
                                messagesState = messagesState,
                                trainerBusy = trainerBusy,
                                aiTaskState = aiTaskState,
                                hasActiveRoute = activeRoute != null && stops.isNotEmpty(),
                                selectedVoice = selectedVoice,
                                autoSpeakReplies = autoSpeakReplies,
                                ttsLoadingMessageId = ttsLoadingMessageId,
                                playingMessageId = playingMessageId,
                                onSaveRule = viewModel::saveManualRule,
                                onUpdateRule = viewModel::updateExistingRule,
                                onDeleteRule = viewModel::deleteRule,
                                onSeedCommonRules = viewModel::seedCommonShorthandRules,
                                onSendTrainerMessage = viewModel::sendTrainerMessage,
                                onApplyProposedRule = viewModel::applyProposedRuleFromMessage,
                                onRedecodeActiveRoute = viewModel::redecodeActiveRouteWithCurrentRules,
                                onSelectVoice = viewModel::selectGeminiVoice,
                                onPreviewVoice = viewModel::previewGeminiVoice,
                                onToggleAutoSpeak = viewModel::setAutoSpeakReplies,
                                onSpeakMessage = viewModel::speakMessage,
                                onStopSpeaking = viewModel::stopSpeaking
                            )
                        }
                    }
                }
            }
        }
    }
}
