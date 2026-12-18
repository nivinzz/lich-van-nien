package com.example.lockscreen

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.LichVanNienApp
import com.example.MainActivity
import com.example.calendar.VietnameseLunarCalendar
import com.example.data.local.TaskEntity
import com.example.data.preferences.AppThemePreset
import com.example.ui.components.LockscreenInfoQrBanner
import com.example.ui.components.LockscreenOwnerInfoCentered
import com.example.ui.components.ThemedBackdrop
import com.example.ui.components.ThemedCard
import com.example.ui.theme.FontDefinitions
import com.example.ui.theme.LichVanNienTheme
import com.example.ui.theme.LocalThemeConfig
import com.example.ui.theme.ThemePresets
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

class LockScreenActivity : ComponentActivity() {

    private var uiResetCounter by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hasActiveInstance = true
        configureLockScreenWindow()
        enableEdgeToEdge()

        val app = application as LichVanNienApp
        val themeFlow = app.themePreferencesRepository.themeConfigFlow
        val pendingTasksFlow = app.taskRepository.observePendingTasks()

        setContent {
            val themeConfig by themeFlow.collectAsStateWithLifecycle(
                initialValue = ThemePresets.forPreset(AppThemePreset.IMPERIAL_LACQUER)
            )
            val pendingTasks by pendingTasksFlow.collectAsStateWithLifecycle(initialValue = emptyList())

            BackHandler {
                exitToLockOrHome()
            }

            LichVanNienTheme(themeConfig = themeConfig) {
                LockScreenStandbyContent(
                    resetKey = uiResetCounter,
                    pendingTasks = pendingTasks,
                    onSwipeUpExit = { exitToLockOrHome() },
                    onOpenMainApp = { openMainAppAfterUnlock() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureLockScreenWindow()
        uiResetCounter++
    }

    override fun onResume() {
        super.onResume()
        hasActiveInstance = true
        isCurrentlyVisible = true
        com.example.data.preferences.ThemePreferencesRepository.setLockscreenActivityVisibleSync(this, true)
        LockScreenService.dismissFallback(this)
    }

    override fun onPause() {
        isCurrentlyVisible = false
        com.example.data.preferences.ThemePreferencesRepository.setLockscreenActivityVisibleSync(this, false)
        super.onPause()
    }

    override fun onStop() {
        isCurrentlyVisible = false
        com.example.data.preferences.ThemePreferencesRepository.setLockscreenActivityVisibleSync(this, false)
        super.onStop()
    }

    override fun onDestroy() {
        isCurrentlyVisible = false
        hasActiveInstance = false
        com.example.data.preferences.ThemePreferencesRepository.setLockscreenActivityVisibleSync(this, false)
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    private fun exitToLockOrHome() {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguardManager != null && keyguardManager.isKeyguardLocked && !keyguardManager.isKeyguardSecure) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                keyguardManager.requestDismissKeyguard(
                    this,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() {
                            finishNoAnim()
                        }

                        override fun onDismissCancelled() {
                            finishNoAnim()
                        }
                    }
                )
                return
            }
        }
        // If device has PIN/Pattern/Password (isKeyguardSecure), finishing drops straight to system lock screen.
        // If device is already unlocked or has no lockscreen, finishing returns straight to home screen.
        finishNoAnim()
    }

    private fun openMainAppAfterUnlock() {
        val launchMain = {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            )
            finishNoAnim()
        }
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            keyguardManager != null &&
            keyguardManager.isKeyguardLocked
        ) {
            keyguardManager.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        launchMain()
                    }
                }
            )
        } else {
            launchMain()
        }
    }

    @Suppress("DEPRECATION")
    private fun finishNoAnim() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            finishAndRemoveTask()
        } else {
            finish()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        @Volatile
        var isCurrentlyVisible: Boolean = false

        @Volatile
        var hasActiveInstance: Boolean = false
    }
}

@Composable
private fun LockScreenStandbyContent(
    resetKey: Int,
    pendingTasks: List<TaskEntity>,
    onSwipeUpExit: () -> Unit,
    onOpenMainApp: () -> Unit
) {
    var now by remember { mutableStateOf(ZonedDateTime.now(VietnameseLunarCalendar.VIETNAM_ZONE)) }
    LaunchedEffect(Unit) {
        while (isActive) {
            now = ZonedDateTime.now(VietnameseLunarCalendar.VIETNAM_ZONE)
            delay(1000L)
        }
    }

    val today = now.toLocalDate()
    val dayInfo = remember(today, now.hour) {
        VietnameseLunarCalendar.getDayInfo(today, now.hour)
    }
    val themeCfgForCount = LocalThemeConfig.current
    val todayTasks = remember(pendingTasks, today, themeCfgForCount.showOwnerInfo, themeCfgForCount.showLockscreenQr) {
        val epoch = today.toEpochDay()
        val limit = if (themeCfgForCount.showOwnerInfo || themeCfgForCount.showLockscreenQr) 2 else 3
        pendingTasks.filter { it.dateEpochDay == epoch }.take(limit)
    }

    val dragOffsetY = remember { Animatable(0f) }
    LaunchedEffect(resetKey) {
        dragOffsetY.snapTo(0f)
    }
    val scope = rememberCoroutineScope()

    val infiniteTransition = rememberInfiniteTransition(label = "swipe_hint")
    val bounceOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = -8f,
        animationSpec = infiniteRepeatable(
            animation = tween(950),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bounce"
    )

    ThemedBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, dragAmount ->
                            val next = (dragOffsetY.value + dragAmount).coerceAtMost(0f)
                            scope.launch { dragOffsetY.snapTo(next) }
                        },
                        onDragEnd = {
                            scope.launch {
                                if (dragOffsetY.value < -180f) {
                                    dragOffsetY.animateTo(-1200f, tween(180))
                                    onSwipeUpExit()
                                } else {
                                    dragOffsetY.animateTo(0f, tween(220))
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffsetY.animateTo(0f, tween(220)) }
                        }
                    )
                },
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top: ONE compact frame — clock on the left, solar + lunar date (2 rows) on the right
                val themeCfg = LocalThemeConfig.current
                ThemedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lockscreen_header_card"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = now.format(DateTimeFormatter.ofPattern("HH:mm")),
                            style = FontDefinitions.resolveTextStyle(
                                baseStyle = MaterialTheme.typography.headlineLarge.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                elementStyle = themeCfg.clockStyle,
                                customFontPath = themeCfg.customFontPath
                            ),
                            color = FontDefinitions.resolveColor(
                                themeCfg.clockStyle,
                                MaterialTheme.colorScheme.primary
                            ),
                            maxLines = 1,
                            modifier = Modifier.testTag("lockscreen_clock_text")
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${dayInfo.dayOfWeekLabel}, ${today.dayOfMonth}/${today.monthValue}/${today.year}",
                                style = FontDefinitions.resolveTextStyle(
                                    baseStyle = MaterialTheme.typography.titleSmall,
                                    elementStyle = themeCfg.solarTextStyle,
                                    customFontPath = themeCfg.customFontPath
                                ),
                                color = FontDefinitions.resolveColor(
                                    themeCfg.solarTextStyle,
                                    MaterialTheme.colorScheme.onSurface
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Âm lịch: ${dayInfo.lunarDate.day}/${dayInfo.lunarDate.month} " +
                                    "${VietnameseLunarCalendar.lunarMonthVietnamese(dayInfo.lunarDate.month, dayInfo.lunarDate.isLeap)} • " +
                                    "Năm ${dayInfo.yearCanChi}",
                                style = FontDefinitions.resolveTextStyle(
                                    baseStyle = MaterialTheme.typography.labelMedium,
                                    elementStyle = themeCfg.lunarTextStyle,
                                    customFontPath = themeCfg.customFontPath
                                ),
                                color = FontDefinitions.resolveColor(
                                    themeCfg.lunarTextStyle,
                                    MaterialTheme.colorScheme.primary
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Middle: clean standby screen — only owner info (if enabled), centered
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    LockscreenOwnerInfoCentered(config = themeCfg)
                }

                // Bottom: QR (if enabled) + Open Full App + Swipe Up Handle
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LockscreenInfoQrBanner(
                        config = themeCfg,
                        qrSize = 170.dp,
                        separateQrCard = true,
                        includeOwnerInfo = false
                    )
                    FilledTonalButton(
                        onClick = onOpenMainApp,
                        modifier = Modifier.testTag("lockscreen_open_app_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Vào Lịch Vạn Niên")
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.offset(y = bounceOffset.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "Vuốt lên để thoát về màn khóa / màn hình chính",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
