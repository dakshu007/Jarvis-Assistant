package com.jarvis.assistant

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.AssistantSettings
import com.jarvis.core.security.BiometricAuthManager
import com.jarvis.core.ui.JarvisIcons
import com.jarvis.core.ui.JarvisTheme
import com.jarvis.core.ui.PendingConfirmationUi
import com.jarvis.core.ui.RiskConfirmationDialog
import com.jarvis.device.RuntimeServiceHooks
import com.jarvis.feature.conversation.ConversationScreen
import com.jarvis.feature.home.HomeScreen
import com.jarvis.feature.home.VoiceModeScreen
import com.jarvis.feature.integrations.IntegrationsAndSecurityScreen
import com.jarvis.feature.memory.MemoryScreen
import com.jarvis.feature.routines.RoutinesScreen
import com.jarvis.feature.settings.OnboardingScreen
import com.jarvis.feature.settings.SettingsScreen
import com.jarvis.service.JarvisCoordinator
import com.jarvis.vision.VisionProcessor
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

private enum class TopTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME("home", "Home", JarvisIcons.Home),
    CHAT("chat", "Chat", JarvisIcons.Chat),
    ROUTINES("routines", "Routines", JarvisIcons.Routines),
    MEMORY("memory", "Memory", JarvisIcons.Memory),
    SAFETY("integrations", "Safety", JarvisIcons.ShieldCheck)
}

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var coordinator: JarvisCoordinator
    @Inject lateinit var biometricAuthManager: BiometricAuthManager
    @Inject lateinit var visionProcessor: VisionProcessor

    private var openVoiceRequested by mutableStateOf(false)
    private var requestedTab by mutableStateOf<String?>(null)

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        visionProcessor.setScreenCaptureGrant(result.resultCode, result.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleLaunchIntent(intent)

        RuntimeServiceHooks.screenCaptureRequester = {
            runOnUiThread {
                val mpm = getSystemService(MediaProjectionManager::class.java)
                if (mpm != null) {
                    screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
                }
            }
        }

        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AssistantSettings())
            val pendingApproval by coordinator.pendingApproval.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()

            JarvisTheme(
                themeMode = settings.themeMode,
                reducedMotionOverride = settings.reducedMotion
            ) {
                JarvisRootShell(
                    onboardingCompleted = settings.onboardingCompleted,
                    openVoiceRequested = openVoiceRequested,
                    requestedTab = requestedTab,
                    onConsumeIntentFlags = {
                        openVoiceRequested = false
                        requestedTab = null
                    },
                    onStartVoiceTurn = { coordinator.triggerInteractiveVoiceTurn(speakGreeting = false) }
                )

                pendingApproval?.let { approval ->
                    RiskConfirmationDialog(
                        pending = PendingConfirmationUi(
                            toolId = approval.toolId,
                            title = approval.title,
                            description = approval.description,
                            riskLevel = approval.riskLevel,
                            requireBiometric = approval.requireBiometric
                        ),
                        onConfirm = {
                            if (approval.requireBiometric && biometricAuthManager.canAuthenticate()) {
                                scope.launch {
                                    val ok = biometricAuthManager.authenticate(
                                        activity = this@MainActivity,
                                        title = approval.title,
                                        subtitle = "Verify identity for sensitive JARVIS action"
                                    )
                                    coordinator.resolvePendingApproval(approved = ok, biometricVerified = ok)
                                }
                            } else {
                                coordinator.resolvePendingApproval(approved = true, biometricVerified = false)
                            }
                        },
                        onDeny = {
                            coordinator.resolvePendingApproval(approved = false, biometricVerified = false)
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        intent ?: return
        if (intent.action == Intent.ACTION_ASSIST ||
            intent.action == Intent.ACTION_VOICE_COMMAND ||
            intent.getBooleanExtra("extra_open_voice_mode", false)
        ) {
            openVoiceRequested = true
        }
        intent.getStringExtra("extra_open_tab")?.let { tab ->
            requestedTab = tab
        }
    }

    override fun onDestroy() {
        RuntimeServiceHooks.screenCaptureRequester = null
        super.onDestroy()
    }
}

@Composable
private fun JarvisRootShell(
    onboardingCompleted: Boolean,
    openVoiceRequested: Boolean,
    requestedTab: String?,
    onConsumeIntentFlags: () -> Unit,
    onStartVoiceTurn: () -> Unit
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    LaunchedEffect(openVoiceRequested, requestedTab) {
        if (openVoiceRequested) {
            navController.navigate("voice_mode") { launchSingleTop = true }
            onStartVoiceTurn()
            onConsumeIntentFlags()
        } else if (requestedTab != null) {
            navController.navigate(requestedTab) { launchSingleTop = true }
            onConsumeIntentFlags()
        }
    }

    val startDest = remember(onboardingCompleted) {
        if (onboardingCompleted) TopTab.HOME.route else "onboarding"
    }

    val showBottomBar = currentRoute in TopTab.entries.map { it.route }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TopTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(TopTab.HOME.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = startDest
            ) {
                composable("onboarding") {
                    OnboardingScreen(
                        onFinished = {
                            navController.navigate(TopTab.HOME.route) {
                                popUpTo("onboarding") { inclusive = true }
                            }
                        }
                    )
                }
                composable(TopTab.HOME.route) {
                    HomeScreen(
                        onOpenVoiceMode = { navController.navigate("voice_mode") },
                        onOpenConversation = { navController.navigate(TopTab.CHAT.route) },
                        onOpenSettings = { navController.navigate("settings") }
                    )
                }
                composable("voice_mode") {
                    VoiceModeScreen(
                        onExitVoiceMode = { navController.popBackStack() },
                        onSwitchToText = {
                            navController.popBackStack()
                            navController.navigate(TopTab.CHAT.route)
                        }
                    )
                }
                composable(TopTab.CHAT.route) {
                    ConversationScreen()
                }
                composable(TopTab.ROUTINES.route) {
                    RoutinesScreen()
                }
                composable(TopTab.MEMORY.route) {
                    MemoryScreen()
                }
                composable(TopTab.SAFETY.route) {
                    IntegrationsAndSecurityScreen()
                }
                composable("settings") {
                    SettingsScreen(
                        onReopenOnboarding = { navController.navigate("onboarding") }
                    )
                }
            }
        }
    }
}
