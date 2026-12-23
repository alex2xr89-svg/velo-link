package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.cloud.GoogleAuthHelper
import com.example.model.ConnectionStatus
import com.example.model.TransportType
import com.example.service.VeloLinkHub
import com.example.ui.ConnectionPermissionsTab
import com.example.ui.StereoSettingsTab
import com.example.ui.VeloLinkViewModel
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.VeloStatusPill
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusMuted
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.SurfaceLow
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VeloLinkTheme
import com.example.update.AppUpdateChecker

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            VeloLinkRoot()
        }
    }
}

@Composable
private fun VeloLinkRoot(viewModel: VeloLinkViewModel = viewModel()) {
    val stereoSettings by viewModel.stereoSettings.collectAsStateWithLifecycle()
    VeloLinkTheme(accentStyle = stereoSettings.accentStyle) {
        VeloLinkApp(viewModel = viewModel)
    }
}

@Composable
private fun VeloLinkApp(viewModel: VeloLinkViewModel) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var connectionResetTick by rememberSaveable { mutableIntStateOf(0) }
    var stereoResetTick by rememberSaveable { mutableIntStateOf(0) }

    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val syncFeedback by viewModel.syncFeedback.collectAsStateWithLifecycle()
    val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val accent = MaterialTheme.colorScheme.primary
    val accentContainer = MaterialTheme.colorScheme.primaryContainer

    // Refresh permission and paired Bluetooth states whenever user returns from system settings
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        viewModel.checkForAppUpdate(manual = false)
        try {
            val cm = CredentialManager.create(context)
            GoogleAuthHelper.attemptAutoSignIn(
                context = context,
                credentialManager = cm,
                scope = scope,
                onAuthSuccess = { user -> viewModel.onGoogleSignedIn(user) },
                onUnauthenticated = {}
            )
        } catch (_: Exception) {
        }
    }

    availableUpdate?.let { info ->
        AppUpdateDialog(
            currentVersionName = BuildConfig.VERSION_NAME,
            updateInfo = info,
            onDownload = {
                val opened = AppUpdateChecker.openDownloadUrl(context, info)
                if (!opened) {
                    VeloLinkHub.setFeedback("No se pudo abrir el enlace de descarga")
                }
                viewModel.dismissUpdateDialog()
            },
            onDismiss = { viewModel.dismissUpdateDialog() }
        )
    }

    LaunchedEffect(syncFeedback) {
        val msg = syncFeedback ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }

    val (pillLabel, pillColor) = when (val st = connectionStatus) {
        is ConnectionStatus.Connected -> when (st.transport) {
            TransportType.TCP -> "Wi-Fi" to accent
            TransportType.RFCOMM -> "Bluetooth" to accent
            TransportType.CLOUD -> "Nube" to StatusInfo
            TransportType.NONE -> "Enlazado" to accent
        }
        is ConnectionStatus.Connecting -> "Conectando" to StatusWarning
        is ConnectionStatus.Discovering -> "Buscando" to StatusWarning
        is ConnectionStatus.Error -> "Sin enlace" to StatusError
        ConnectionStatus.Disconnected -> "Desconectado" to StatusMuted
    }

    val tabConnectionTitle = stringResource(R.string.tab_connection)
    val tabSettingsTitle = stringResource(R.string.tab_settings)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = ObsidianBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = SurfaceLow,
                        tonalElevation = 0.dp
                    ) {
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = {
                                if (selectedTab == 0) connectionResetTick++ else selectedTab = 0
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 0) Icons.Rounded.Link else Icons.Outlined.Link,
                                    contentDescription = tabConnectionTitle
                                )
                            },
                            label = { Text(tabConnectionTitle, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = accent,
                                selectedTextColor = accent,
                                indicatorColor = accentContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            ),
                            modifier = Modifier.testTag("tab_connection")
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = {
                                if (selectedTab == 1) stereoResetTick++ else selectedTab = 1
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 1) Icons.Rounded.Tune else Icons.Outlined.Tune,
                                    contentDescription = tabSettingsTitle
                                )
                            },
                            label = { Text(tabSettingsTitle, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = accent,
                                selectedTextColor = accent,
                                indicatorColor = accentContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            ),
                            modifier = Modifier.testTag("tab_settings")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail) {
                    NavigationRail(
                        containerColor = SurfaceLow,
                        modifier = Modifier
                            .fillMaxHeight()
                            .statusBarsPadding()
                    ) {
                        Spacer(modifier = Modifier.size(16.dp))
                        NavigationRailItem(
                            selected = selectedTab == 0,
                            onClick = {
                                if (selectedTab == 0) connectionResetTick++ else selectedTab = 0
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 0) Icons.Rounded.Link else Icons.Outlined.Link,
                                    contentDescription = tabConnectionTitle
                                )
                            },
                            label = { Text("Conexión") },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = accent,
                                selectedTextColor = accent,
                                indicatorColor = accentContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            ),
                            modifier = Modifier.testTag("rail_connection")
                        )
                        NavigationRailItem(
                            selected = selectedTab == 1,
                            onClick = {
                                if (selectedTab == 1) stereoResetTick++ else selectedTab = 1
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 1) Icons.Rounded.Tune else Icons.Outlined.Tune,
                                    contentDescription = tabSettingsTitle
                                )
                            },
                            label = { Text("Estéreo") },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = accent,
                                selectedTextColor = accent,
                                indicatorColor = accentContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            ),
                            modifier = Modifier.testTag("rail_settings")
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    accent.copy(alpha = 0.09f),
                                    ObsidianBg,
                                    ObsidianBg
                                ),
                                endY = 260f
                            )
                        )
                ) {
                    // Clean companion header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 680.dp)
                                .align(Alignment.CenterHorizontally)
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(accent)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = if (selectedTab == 0) tabConnectionTitle else tabSettingsTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            VeloStatusPill(
                                label = pillLabel,
                                dotColor = pillColor,
                                modifier = Modifier.testTag("header_status_pill")
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = BorderSubtle.copy(alpha = 0.6f))
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = 680.dp)
                                .fillMaxWidth()
                        ) {
                            if (selectedTab == 0) {
                                ConnectionPermissionsTab(
                                    viewModel = viewModel,
                                    resetTick = connectionResetTick,
                                    contentPadding = innerPadding
                                )
                            } else {
                                StereoSettingsTab(
                                    viewModel = viewModel,
                                    resetTick = stereoResetTick,
                                    contentPadding = innerPadding
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
