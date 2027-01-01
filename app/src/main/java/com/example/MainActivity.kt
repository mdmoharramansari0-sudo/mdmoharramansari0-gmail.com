package com.example

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.auth.performSignOut
import com.example.data.LinkCodeUtils
import com.example.data.LiveRoomRepository
import com.example.ui.LiveCamViewModel
import com.example.ui.RoomsUiState
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.HostCameraScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.LiveCamTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

private const val ROUTE_WELCOME = "welcome"
private const val ROUTE_MONITOR_HUB = "monitor_hub"
private const val ROUTE_MONITOR = "monitor/{roomId}"
private const val ROUTE_CAMERA = "camera/{roomId}"

class MainActivity : ComponentActivity() {

    private var pendingCameraCode by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb())
        )
        pendingCameraCode = LinkCodeUtils.extractRoomCode(intent?.dataString)

        setContent {
            LiveCamTheme {
                LiveCamAppRouter(
                    deepLinkCameraCode = pendingCameraCode,
                    onDeepLinkConsumed = { pendingCameraCode = null },
                    onKeepScreenAwake = { keepOn ->
                        if (keepOn) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val extracted = LinkCodeUtils.extractRoomCode(intent.dataString)
        if (extracted != null) {
            pendingCameraCode = extracted
        }
    }
}

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth -> trySend(auth.currentUser) }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
private fun LiveCamAppRouter(
    deepLinkCameraCode: String?,
    onDeepLinkConsumed: () -> Unit,
    onKeepScreenAwake: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val repository = remember(context) { LiveRoomRepository(context) }
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val navController = rememberNavController()

    // Deep link on Camera phone opens Camera mode DIRECTLY with ZERO sign-in!
    LaunchedEffect(deepLinkCameraCode) {
        val code = deepLinkCameraCode ?: return@LaunchedEffect
        navController.navigate("camera/$code") {
            launchSingleTop = true
        }
        onDeepLinkConsumed()
    }

    NavHost(
        navController = navController,
        startDestination = ROUTE_WELCOME
    ) {
        composable(ROUTE_WELCOME) {
            DisposableEffect(Unit) {
                onKeepScreenAwake(false)
                onDispose {}
            }
            WelcomeScreen(
                isSignedIn = currentUser != null,
                onOpenMonitorHub = {
                    navController.navigate(ROUTE_MONITOR_HUB)
                },
                onStartCameraByCode = { code ->
                    // NO sign-in needed for Camera phone!
                    navController.navigate("camera/$code")
                }
            )
        }

        composable(ROUTE_MONITOR_HUB) {
            val user = currentUser
            if (user == null) {
                LaunchedEffect(Unit) {
                    navController.popBackStack(ROUTE_WELCOME, inclusive = false)
                }
            } else {
                key(user.uid) {
                    val vm: LiveCamViewModel = viewModel(
                        key = user.uid,
                        factory = viewModelFactory {
                            initializer {
                                val app = checkNotNull(this[APPLICATION_KEY])
                                LiveCamViewModel(LiveRoomRepository(app), user.uid)
                            }
                        }
                    )
                    val roomsState by vm.roomsState.collectAsStateWithLifecycle()
                    val isCreating by vm.isCreatingRoom.collectAsStateWithLifecycle()
                    val actionError by vm.actionError.collectAsStateWithLifecycle()

                    DisposableEffect(Unit) {
                        onKeepScreenAwake(false)
                        onDispose {}
                    }

                    val rooms = (roomsState as? RoomsUiState.Success)?.rooms.orEmpty()
                    val errorMsg = actionError ?: (roomsState as? RoomsUiState.Error)?.message

                    HomeScreen(
                        rooms = rooms,
                        isCreatingRoom = isCreating,
                        errorMessage = errorMsg,
                        onBack = { navController.popBackStack() },
                        onCreateLink = { label ->
                            vm.generateCameraLink(label) { roomId ->
                                navController.navigate("monitor/$roomId")
                            }
                        },
                        onOpenMonitor = { roomId ->
                            navController.navigate("monitor/$roomId")
                        },
                        onDeleteRoom = { roomId ->
                            vm.deleteLink(roomId)
                        },
                        onSignOut = {
                            performSignOut(credentialManager, scope) {
                                navController.popBackStack(ROUTE_WELCOME, inclusive = false)
                            }
                        }
                    )
                }
            }
        }

        composable(
            route = ROUTE_MONITOR,
            arguments = listOf(navArgument("roomId") { type = NavType.StringType })
        ) { backStackEntry ->
            val roomId = backStackEntry.arguments?.getString("roomId") ?: return@composable
            val user = currentUser
            if (user == null) {
                LaunchedEffect(Unit) {
                    navController.popBackStack(ROUTE_WELCOME, inclusive = false)
                }
            } else {
                DisposableEffect(Unit) {
                    onKeepScreenAwake(true)
                    onDispose { onKeepScreenAwake(false) }
                }
                MonitorScreen(
                    roomId = roomId,
                    repository = repository,
                    onExit = { navController.popBackStack() }
                )
            }
        }

        // Camera sender route — works with NO sign-in!
        composable(
            route = ROUTE_CAMERA,
            arguments = listOf(navArgument("roomId") { type = NavType.StringType })
        ) { backStackEntry ->
            val roomId = backStackEntry.arguments?.getString("roomId") ?: return@composable
            DisposableEffect(Unit) {
                onKeepScreenAwake(true)
                onDispose { onKeepScreenAwake(false) }
            }
            HostCameraScreen(
                roomId = roomId,
                repository = repository,
                onExit = { navController.popBackStack() }
            )
        }
    }
}
