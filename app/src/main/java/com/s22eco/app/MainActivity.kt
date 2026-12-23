package com.s22eco.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            S22EcoTheme {
                S22EcoRootScreen()
            }
        }
    }
}

@Composable
private fun S22EcoTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !dark -> dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFF5EEAD4), secondary = Color(0xFF99F6E4))
        else -> lightColorScheme(primary = Color(0xFF0F766E), secondary = Color(0xFF0D9488))
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun S22EcoRootScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    var lang by remember { mutableStateOf(AppPrefs.getLanguage(context)) }
    val s = stringsFor(lang)
    val layoutDir = if (lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr

    val hzCaps = remember { HzHelper.detectCaps(context) }

    var tab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(StatusSnapshot()) }
    var apps by remember { mutableStateOf(AppPrefs.getAllApps(context)) }
    var appStates by remember {
        mutableStateOf(emptyMap<String, AppRuntimeState>())
    }
    var activeHz by remember { mutableStateOf<Int?>(null) }
    var showStatusBarHz by remember { mutableStateOf(false) }
    var diagText by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showStatusBarHz = true
            activeHz?.let { HzHelper.showHzNotification(context, it, lang == "ar") }
        } else {
            showStatusBarHz = false
            scope.launch {
                snackbarHostState.showSnackbar(
                    if (lang == "ar") "لم يتم منح صلاحية الإشعارات" else "Notification permission denied"
                )
            }
        }
    }

    fun refreshAll() {
        scope.launch {
            busy = true
            status = RootHelper.readStatus()
            if (status.isRoot) {
                appStates = RootHelper.readAppStates(apps)
                activeHz = RefreshRateScript.getActiveHz(context)
                if (showStatusBarHz) {
                    val hz = activeHz
                    if (hz != null) {
                        HzHelper.showHzNotification(context, hz, lang == "ar")
                    } else {
                        HzHelper.hideHzNotification(context)
                    }
                }
            } else {
                activeHz = null
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refreshAll() }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = s.appTitle,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        TextButton(onClick = {
                            val next = if (lang == "ar") "en" else "ar"
                            lang = next
                            AppPrefs.setLanguage(context, next)
                            if (showStatusBarHz) {
                                activeHz?.let { HzHelper.showHzNotification(context, it, next == "ar") }
                            }
                        }) {
                            Text(s.langToggle, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { refreshAll() }, enabled = !busy) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Rounded.Dashboard, contentDescription = null) },
                        label = { Text(s.tabHome) }
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.Rounded.Apps, contentDescription = null) },
                        label = { Text(s.tabApps) }
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Rounded.BugReport, contentDescription = null) },
                        label = { Text(s.tabDiag) }
                    )
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                when (tab) {
                    0 -> HomeTab(
                        lang = lang,
                        s = s,
                        status = status,
                        busy = busy,
                        hzCaps = hzCaps,
                        activeHz = activeHz,
                        showStatusBarHz = showStatusBarHz,
                        onToggleStatusBar = { enable ->
                            if (!enable) {
                                showStatusBarHz = false
                                HzHelper.hideHzNotification(context)
                            } else {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        showStatusBarHz = true
                                        activeHz?.let {
                                            HzHelper.showHzNotification(context, it, lang == "ar")
                                        }
                                    } else {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                } else {
                                    showStatusBarHz = true
                                    activeHz?.let {
                                        HzHelper.showHzNotification(context, it, lang == "ar")
                                    }
                                }
                            }
                        },
                        onApplyHz = { peakHz, idleHz, aodHz ->
                            scope.launch {
                                busy = true
                                val ok = RefreshRateScript.start(context, peakHz, idleHz, aodHz)
                                activeHz = if (ok) peakHz else RefreshRateScript.getActiveHz(context)
                                if (ok && showStatusBarHz) {
                                    HzHelper.showHzNotification(context, peakHz, lang == "ar")
                                }
                                busy = false
                                snackbarHostState.showSnackbar(
                                    if (ok) s.appliedMsg else s.actionFailed
                                )
                            }
                        },
                        onStopHz = {
                            scope.launch {
                                busy = true
                                val ok = RefreshRateScript.stop(context)
                                if (ok) {
                                    activeHz = null
                                    HzHelper.hideHzNotification(context)
                                }
                                busy = false
                                snackbarHostState.showSnackbar(
                                    if (ok) s.appliedMsg else s.actionFailed
                                )
                            }
                        },
                        onApplyProfile = { profile ->
                            scope.launch {
                                busy = true
                                val res = RootHelper.applyProfile(profile)
                                status = RootHelper.readStatus()
                                busy = false
                                snackbarHostState.showSnackbar(
                                    if (res.success) s.appliedMsg else s.actionFailed
                                )
                            }
                        },
                        onResetClick = { showResetDialog = true }
                    )

                    1 -> AppsTab(
                        s = s,
                        apps = apps,
                        appStates = appStates,
                        busy = busy,
                        isRoot = status.isRoot,
                        onAddClick = { showAddDialog = true },
                        onSetRestriction = { app, restrict ->
                            scope.launch {
                                busy = true
                                val res = RootHelper.setAppRestriction(
                                    app.userId,
                                    app.packageName,
                                    restrict
                                )
                                if (res.success) {
                                    val updated = RootHelper.readAppStates(listOf(app))
                                    appStates = appStates + updated
                                }
                                busy = false
                                snackbarHostState.showSnackbar(
                                    if (res.success) s.actionDone else s.actionFailed
                                )
                            }
                        },
                        onDeleteCustom = { app ->
                            val newCustom = AppPrefs.getCustomApps(context)
                                .filterNot { it.key == app.key }
                            AppPrefs.saveCustomApps(context, newCustom)
                            apps = AppPrefs.getAllApps(context)
                        }
                    )

                    2 -> DiagTab(
                        s = s,
                        diagText = diagText,
                        busy = busy,
                        onRun = {
                            scope.launch {
                                busy = true
                                val res = RootHelper.readDiagnostics()
                                busy = false
                                if (res.success) {
                                    diagText = res.output.ifBlank { s.emptyDiag }
                                } else {
                                    snackbarHostState.showSnackbar(s.actionFailed)
                                }
                            }
                        },
                        onCopy = {
                            if (diagText.isNotBlank()) {
                                clipboard.setText(AnnotatedString(diagText))
                                scope.launch { snackbarHostState.showSnackbar(s.copiedMsg) }
                            }
                        }
                    )
                }
            }
        }

        if (showAddDialog) {
            AddPackageDialog(
                s = s,
                onDismiss = { showAddDialog = false },
                onAdd = { userId, pkg, label ->
                    val trimmedPkg = pkg.trim()
                    if (!isValidPackageName(trimmedPkg)) {
                        scope.launch { snackbarHostState.showSnackbar(s.invalidPkg) }
                        return@AddPackageDialog
                    }
                    if (apps.any { it.userId == userId && it.packageName == trimmedPkg }) {
                        scope.launch { snackbarHostState.showSnackbar(s.duplicatePkg) }
                        return@AddPackageDialog
                    }
                    val newEntry = ManagedApp(
                        userId = userId,
                        packageName = trimmedPkg,
                        displayName = label.trim().ifBlank { trimmedPkg },
                        isCustom = true
                    )
                    val newCustom = AppPrefs.getCustomApps(context) + newEntry
                    AppPrefs.saveCustomApps(context, newCustom)
                    apps = AppPrefs.getAllApps(context)
                    showAddDialog = false
                    if (status.isRoot) {
                        scope.launch {
                            busy = true
                            val updated = RootHelper.readAppStates(listOf(newEntry))
                            appStates = appStates + updated
                            busy = false
                        }
                    }
                }
            )
        }

        if (showResetDialog) {
            AlertDialog(
                onDismissRequest = { showResetDialog = false },
                title = { Text(s.resetConfirmTitle) },
                text = { Text(s.resetConfirmBody) },
                confirmButton = {
                    Button(onClick = {
                        showResetDialog = false
                        scope.launch {
                            busy = true
                            val res = RootHelper.resetBatteryStats()
                            busy = false
                            snackbarHostState.showSnackbar(
                                if (res.success) s.resetDone else s.actionFailed
                            )
                        }
                    }) {
                        Text(s.confirm)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showResetDialog = false }) {
                        Text(s.cancel)
                    }
                }
            )
        }
    }
}

@Composable
private fun HomeTab(
    lang: String,
    s: AppStrings,
    status: StatusSnapshot,
    busy: Boolean,
    hzCaps: DeviceHzCaps,
    activeHz: Int?,
    showStatusBarHz: Boolean,
    onToggleStatusBar: (Boolean) -> Unit,
    onApplyHz: (peakHz: Int, idleHz: Int, aodHz: Int) -> Unit,
    onStopHz: () -> Unit,
    onApplyProfile: (PowerProfile) -> Unit,
    onResetClick: () -> Unit
) {
    val ecoDesc = DeviceDetector.formatTargetsSummary(
        status.deviceProfile.eco,
        status.deviceProfile.gpuBackend,
        lang
    )
    val maxEcoDesc = DeviceDetector.formatTargetsSummary(
        status.deviceProfile.maxEco,
        status.deviceProfile.gpuBackend,
        lang
    )
    val stockDesc = DeviceDetector.formatTargetsSummary(
        status.deviceProfile.stock,
        status.deviceProfile.gpuBackend,
        lang
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RootBanner(s = s, isRoot = status.isRoot)
        DeviceInfoCard(lang = lang, profile = status.deviceProfile)

        Text(
            text = s.profilesTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        ProfileButtonCard(
            title = s.profileEco,
            desc = ecoDesc,
            icon = Icons.Rounded.Eco,
            active = status.activeProfile == PowerProfile.ECO,
            enabled = status.isRoot && !busy,
            onClick = { onApplyProfile(PowerProfile.ECO) }
        )

        ProfileButtonCard(
            title = s.profileMaxEco,
            desc = maxEcoDesc,
            icon = Icons.Rounded.BatterySaver,
            active = status.activeProfile == PowerProfile.MAX_ECO,
            enabled = status.isRoot && !busy,
            onClick = { onApplyProfile(PowerProfile.MAX_ECO) }
        )

        ProfileButtonCard(
            title = s.profileStock,
            desc = stockDesc,
            icon = Icons.Rounded.Speed,
            active = status.activeProfile == PowerProfile.STOCK,
            enabled = status.isRoot && !busy,
            onClick = { onApplyProfile(PowerProfile.STOCK) }
        )

        RefreshRateCard(
            lang = lang,
            caps = hzCaps,
            activeHz = activeHz,
            showStatusBarHz = showStatusBarHz,
            enabled = status.isRoot && !busy,
            onToggleStatusBar = onToggleStatusBar,
            onApplyHz = onApplyHz,
            onStopHz = onStopHz
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = s.statusTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                StatusRow(s.cpuPolicy0, formatGhz(status.policy0))
                StatusRow(s.cpuPolicy4, formatGhz(status.policy4))
                StatusRow(s.cpuPolicy7, formatGhz(status.policy7))
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                val gpuValue = when {
                    !status.isRoot -> "—"
                    status.deviceProfile.gpuBackend == GpuBackend.NONE ->
                        if (lang == "ar") "غير متوفر" else "N/A"
                    status.deviceProfile.gpuBackend == GpuBackend.KGSL -> buildString {
                        append(status.gpuMaxPwrLevel?.toString() ?: "—")
                        status.gpuDevfreqMax?.let {
                            append(" (${it / 1_000_000} MHz)")
                        }
                    }
                    else -> status.gpuDevfreqMax?.let { "${it / 1_000_000} MHz" } ?: "—"
                }
                StatusRow(
                    label = s.gpuLevel,
                    value = gpuValue,
                    ltrValue = status.deviceProfile.gpuBackend != GpuBackend.NONE
                )
                StatusRow(
                    label = s.lowPowerLabel,
                    value = if (status.lowPower) s.on else s.off,
                    ltrValue = false
                )
                StatusRow(s.rendererLabel, status.renderer ?: "—")
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                StatusRow(s.batteryLabel, status.batteryLevel?.let { "$it%" } ?: "—")
                StatusRow(
                    s.tempLabel,
                    status.batteryTempC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—"
                )
                StatusRow(s.cyclesLabel, status.batteryCycles?.toString() ?: "—")
                StatusRow(s.protectionLabel, status.batteryProtection?.toString() ?: "—")
            }
        }

        OutlinedButton(
            onClick = onResetClick,
            enabled = status.isRoot && !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.RestartAlt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(s.resetStatsBtn)
        }
    }
}

@Composable
private fun RefreshRateCard(
    lang: String,
    caps: DeviceHzCaps,
    activeHz: Int?,
    showStatusBarHz: Boolean,
    enabled: Boolean,
    onToggleStatusBar: (Boolean) -> Unit,
    onApplyHz: (peakHz: Int, idleHz: Int, aodHz: Int) -> Unit,
    onStopHz: () -> Unit
) {
    val isAr = lang == "ar"
    val peakOptions = remember(caps) {
        caps.supportedRates.filter { it >= 60 }.ifEmpty { listOf(caps.maxHz) }
    }
    var selectedPeak by remember(caps) {
        mutableIntStateOf(
            when {
                activeHz != null && activeHz in peakOptions -> activeHz
                caps.supports96Hz -> 96
                else -> caps.maxHz
            }
        )
    }
    val idleOptions = remember(caps, selectedPeak) {
        caps.supportedRates.filter { it <= selectedPeak }.ifEmpty { listOf(caps.minHz) }
    }
    var selectedIdle by remember(idleOptions) {
        mutableIntStateOf(
            when {
                60 in idleOptions -> 60
                else -> idleOptions.first()
            }
        )
    }
    val aodHz = if (caps.supports10Hz) 10 else caps.minHz

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isAr) "تردد الشاشة (تلقائي)" else "Refresh Rate (Auto)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = activeHz?.let { "${it} Hz (${caps.minHz}–${caps.maxHz})" }
                            ?: "${caps.minHz}–${caps.maxHz} Hz",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (activeHz != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Text(
                text = if (isAr) "تردد التصفح:" else "Browsing Hz:",
                style = MaterialTheme.typography.labelMedium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                peakOptions.forEach { hz ->
                    FilterChip(
                        selected = selectedPeak == hz,
                        onClick = { selectedPeak = hz },
                        enabled = enabled,
                        label = { Text("${hz}Hz", fontSize = 12.sp) }
                    )
                }
            }

            Text(
                text = if (isAr) "تردد التوقف عن اللمس / التكيّفي:" else "Idle / Adaptive Min Hz:",
                style = MaterialTheme.typography.labelMedium
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                idleOptions.forEach { hz ->
                    FilterChip(
                        selected = selectedIdle == hz,
                        onClick = { selectedIdle = hz },
                        enabled = enabled,
                        label = { Text("${hz}Hz", fontSize = 12.sp) }
                    )
                }
            }

            Text(
                text = if (isAr) {
                    "عند انطفاء الشاشة: ${aodHz}Hz" +
                        if (caps.supports10Hz) " (مدعوم)" else " (أقل تردد متاح)"
                } else {
                    "Screen off / AOD: ${aodHz}Hz" +
                        if (caps.supports10Hz) " (supported)" else " (lowest available)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (selectedPeak in 94..98 && caps.isSamsung) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isAr) {
                            "ملاحظة: بعض هواتف سامسونج لا تدعم تردد 96Hz في وضع توفير الطاقة؛ قد يكون غير مستقر ويمكن أن تومض الشاشة عند التفعيل."
                        } else {
                            "Note: Some Samsung devices do not support 96Hz reliably in Power Save mode; it may be unstable and cause screen flickering."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isAr) "إظهار التردد بجانب الساعة" else "Show Hz in status bar",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (isAr) {
                            "اختياري — يتطلب منح صلاحية الإشعارات (لا يحتاج قراءة الإشعارات)."
                        } else {
                            "Optional — requires notification permission (not notification access)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = showStatusBarHz,
                    onCheckedChange = onToggleStatusBar
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onApplyHz(selectedPeak, selectedIdle, aodHz) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isAr) "تطبيق" else "Apply")
                }
                OutlinedButton(
                    onClick = onStopHz,
                    enabled = enabled && activeHz != null,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isAr) "إيقاف" else "Stop")
                }
            }
        }
    }
}

@Composable
private fun RootBanner(s: AppStrings, isRoot: Boolean) {
    val bg = if (isRoot) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val fg = if (isRoot) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isRoot) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                tint = fg
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(s.rootReady.takeIf { isRoot } ?: s.rootMissing, color = fg, fontWeight = FontWeight.Bold)
                if (!isRoot) {
                    Text(s.rootMissingHint, color = fg, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DeviceInfoCard(lang: String, profile: DeviceProfile) {
    val isAr = lang == "ar"
    val isGpuKnown = profile.gpuBackend != GpuBackend.NONE
    val gpuBackendLabel = when (profile.gpuBackend) {
        GpuBackend.KGSL -> "Adreno (kgsl-3d0)"
        GpuBackend.EXYNOS_SYSFS -> "Exynos / Xclipse (gpu)"
        GpuBackend.DEVFREQ -> "GPU (devfreq)"
        GpuBackend.NONE -> if (isAr) "غير متوفر على هذا الكيرنل" else "Not exposed"
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = profile.marketingName.ifBlank { Build.MODEL.orEmpty() },
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = profile.modelCode.ifBlank { Build.MODEL.orEmpty() },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isAr) "المعالج:" else "SoC:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = profile.socName.ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isAr) "التحكم في GPU:" else "GPU Ctrl:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                )
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isGpuKnown) LayoutDirection.Ltr else LocalLayoutDirection.current
                ) {
                    Text(
                        text = gpuBackendLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileButtonCard(
    title: String,
    desc: String,
    icon: ImageVector,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val bg = if (active) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val descDir = if (desc.contains("•") || desc.contains(":")) {
        LayoutDirection.Ltr
    } else {
        LocalLayoutDirection.current
    }
    Card(
        onClick = onClick,
        enabled = enabled,
        colors = CardDefaults.cardColors(containerColor = bg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                CompositionLocalProvider(LocalLayoutDirection provides descDir) {
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (active) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String, ltrValue: Boolean = true) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val dir = if (ltrValue) LayoutDirection.Ltr else LocalLayoutDirection.current
        CompositionLocalProvider(LocalLayoutDirection provides dir) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun AppsTab(
    s: AppStrings,
    apps: List<ManagedApp>,
    appStates: Map<String, AppRuntimeState>,
    busy: Boolean,
    isRoot: Boolean,
    onAddClick: () -> Unit,
    onSetRestriction: (ManagedApp, Boolean) -> Unit,
    onDeleteCustom: (ManagedApp) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Button(
                onClick = onAddClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(s.addAppBtn)
            }
        }

        items(apps, key = { it.key }) { app ->
            val state = appStates[app.key]
            val userBadge = when (app.userId) {
                150 -> "u150"
                95 -> "u95"
                else -> "u${app.userId}"
            }
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = app.displayName,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = userBadge,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (app.isCustom) {
                            IconButton(onClick = { onDeleteCustom(app) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete")
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    val stateLine = if (state == null || !state.isAvailable) {
                        s.notInstalled
                    } else {
                        val bText = state.bucket?.toString() ?: "—"
                        val oText = state.runAnyInBg ?: "default"
                        "${s.bucketLabel}: $bText  •  ${s.bgOpLabel}: $oText"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stateLine,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                        if (state != null && state.isAvailable) {
                            Surface(
                                color = if (state.isRestricted) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                },
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = if (state.isRestricted) s.restrictedBadge else s.activeBadge,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { onSetRestriction(app, true) },
                            enabled = isRoot && !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.restrict)
                        }
                        OutlinedButton(
                            onClick = { onSetRestriction(app, false) },
                            enabled = isRoot && !busy,
                            colors = ButtonDefaults.outlinedButtonColors(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.restore)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagTab(
    s: AppStrings,
    diagText: String,
    busy: Boolean,
    onRun: () -> Unit,
    onCopy: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(s.diagTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(s.diagDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRun, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.BugReport, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(s.runDiag)
            }
            OutlinedButton(
                onClick = onCopy,
                enabled = diagText.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(s.copyBtn)
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = diagText.ifBlank { s.emptyDiag },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                )
            }
        }
    }
}

@Composable
private fun AddPackageDialog(
    s: AppStrings,
    onDismiss: () -> Unit,
    onAdd: (userId: Int, packageName: String, label: String) -> Unit
) {
    var pkg by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var userId by remember { mutableIntStateOf(150) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.addDialogTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pkg,
                    onValueChange = { pkg = it },
                    label = { Text(s.pkgHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(s.labelHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(s.userProfileLabel, style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = userId == 0,
                        onClick = { userId = 0 },
                        label = { Text(s.userMain, fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = userId == 150,
                        onClick = { userId = 150 },
                        label = { Text(s.userSecure, fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = userId == 95,
                        onClick = { userId = 95 },
                        label = { Text(s.userDual, fontSize = 11.sp) }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onAdd(userId, pkg, label) }) {
                Text(s.add)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(s.cancel)
            }
        }
    )
}

private fun formatGhz(khz: Long?): String {
    if (khz == null) return "—"
    return String.format(Locale.US, "%.2f GHz", khz / 1_000_000f)
}
