package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.preferences.ThemePreferencesRepository
import com.example.lockscreen.LockScreenActivity
import com.example.lockscreen.LockScreenService

@Composable
fun LockScreenStandbyCard(
    lockscreenEnabled: Boolean,
    onToggleLockscreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    showPinnedCard: Boolean = true,
    onTogglePinnedCard: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    fun checkOverlay(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    fun checkNotif(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

    fun checkListener(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun checkBatteryFree(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            (context.getSystemService(android.content.Context.POWER_SERVICE) as? PowerManager)
                ?.isIgnoringBatteryOptimizations(context.packageName) == true

    var keepAliveGranted by remember { mutableStateOf(checkListener()) }
    var batteryFree by remember { mutableStateOf(checkBatteryFree()) }
    var canDrawOverlays by remember { mutableStateOf(checkOverlay()) }
    var hasNotifPermission by remember { mutableStateOf(checkNotif()) }
    var switchChecked by remember(lockscreenEnabled) {
        mutableStateOf(ThemePreferencesRepository.isLockscreenFlagActive(context) || lockscreenEnabled)
    }

    DisposableEffect(lifecycleOwner, lockscreenEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays = checkOverlay()
                hasNotifPermission = checkNotif()
                keepAliveGranted = checkListener()
                batteryFree = checkBatteryFree()
                val actualFlag = ThemePreferencesRepository.isLockscreenFlagActive(context)
                switchChecked = actualFlag
                if (actualFlag != lockscreenEnabled) {
                    onToggleLockscreen(actualFlag)
                }
                if (actualFlag && canDrawOverlays) {
                    LockScreenService.start(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openOverlaySettings = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
        switchChecked = true
        onToggleLockscreen(true)
        LockScreenService.start(context)
        if (!canDrawOverlays) {
            openOverlaySettings()
        }
    }

    ThemedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("lockscreen_standby_card"),
        highlightBorder = switchChecked
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PhonelinkLock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Chế độ màn hình khóa",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (switchChecked) {
                            "Đang chạy ngầm • Tự hiện khi tắt/mở nguồn"
                        } else {
                            "Bật để luôn hiển thị lịch trên màn hình khóa"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (switchChecked) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = switchChecked,
                onCheckedChange = { enabled ->
                    switchChecked = enabled
                    if (enabled) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            onToggleLockscreen(true)
                            LockScreenService.start(context)
                            if (!canDrawOverlays) {
                                openOverlaySettings()
                            }
                        }
                    } else {
                        onToggleLockscreen(false)
                        LockScreenService.stop(context)
                    }
                },
                modifier = Modifier.testTag("lockscreen_toggle_switch")
            )
        }

        if (switchChecked && onTogglePinnedCard != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Thẻ treo nhỏ cố định",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Giữ thẻ lịch luôn hiện trên màn hình khóa hệ thống & chống tắt ngầm",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = showPinnedCard,
                    onCheckedChange = onTogglePinnedCard,
                    modifier = Modifier.testTag("lockscreen_pinned_card_switch")
                )
            }
        }

        if (switchChecked && !canDrawOverlays) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = openOverlaySettings,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Cho phép hiển thị trên màn hình khóa")
            }
        }

        if (switchChecked && !keepAliveGranted) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Để vuốt tắt app vẫn luôn hiện khi bật/tắt nguồn: cấp quyền \"Truy cập thông báo\" cho Lịch Vạn Niên (app không đọc thông báo nào, chỉ để hệ thống tự gọi dậy app).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lockscreen_keepalive_button")
            ) {
                Text("Cấp quyền chạy ngầm bền vững")
            }
        }

        if (switchChecked && !batteryFree && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lockscreen_battery_button")
            ) {
                Text("Không hạn chế pin cho app")
            }
        }

        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                context.startActivity(
                    Intent(context, LockScreenActivity::class.java)
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("preview_lockscreen_button")
        ) {
            Icon(
                imageVector = Icons.Default.LockClock,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("Xem thử màn hình khóa")
        }

        if (switchChecked && canDrawOverlays) {
            TextButton(
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lockscreen_app_details_button")
            ) {
                Text(
                    text = "Nếu máy chặn chạy ngầm: Mở cài đặt (bật Tự khởi chạy & Pop-up nền)",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
