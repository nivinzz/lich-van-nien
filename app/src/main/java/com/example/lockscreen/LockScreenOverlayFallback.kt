package com.example.lockscreen

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import com.example.calendar.VietnameseLunarCalendar
import com.example.data.preferences.BackgroundSource
import com.example.data.preferences.QrSourceMode
import com.example.data.preferences.ThemePreferencesRepository
import com.example.ui.theme.ThemePresets
import com.example.util.VietQrGenerator
import java.io.File
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Full-screen TYPE_APPLICATION_OVERLAY lockscreen calendar fallback used when an OEM
 * (e.g. HyperOS/MIUI/ColorOS) silently blocks background Activity launches after
 * the user removes the main app task from Recents.
 */
object LockScreenOverlayFallback {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var rootView: View? = null
    private var clockTickRunnable: Runnable? = null

    fun isShowing(): Boolean = rootView != null

    fun show(context: Context) {
        val appContext = context.applicationContext
        mainHandler.post {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(appContext)) {
                return@post
            }
            if (rootView != null) return@post

            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            val snapshot = ThemePreferencesRepository.readThemeSnapshot(appContext)
            val accentColor = snapshot.accentArgb.toInt()
            val textColor = snapshot.textArgb.toInt()
            val secondaryColor = snapshot.secondaryTextArgb.toInt()
            val cardColor = snapshot.cardArgb.toInt()
            val bgColor = snapshot.backgroundArgb.toInt()
            val clockColor = (snapshot.clockColorArgb ?: snapshot.accentArgb).toInt()
            val solarColor = (snapshot.solarTextColorArgb ?: snapshot.textArgb).toInt()
            val lunarColor = (snapshot.lunarTextColorArgb ?: snapshot.accentArgb).toInt()

            val density = appContext.resources.displayMetrics.density
            fun dp(value: Int): Int = (value * density).toInt()

            val container = FrameLayout(appContext).apply {
                setBackgroundColor(bgColor)
                isClickable = true
                isFocusable = true
            }

            // Render user's chosen wallpaper (gallery image or built-in wallpaper) if configured
            val customBitmap = if (
                snapshot.backgroundSourceId == BackgroundSource.CUSTOM_GALLERY.id &&
                !snapshot.customImagePath.isNullOrBlank()
            ) {
                decodeSampledBitmap(snapshot.customImagePath, 1080, 1920)
            } else {
                null
            }
            val builtinDrawableRes = if (
                snapshot.backgroundSourceId != BackgroundSource.CUSTOM_GALLERY.id
            ) {
                ThemePresets.drawableForWallpaperId(snapshot.builtinWallpaperId)
            } else {
                null
            }

            if (customBitmap != null) {
                val bgImage = ImageView(appContext).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(customBitmap)
                }
                container.addView(
                    bgImage,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            } else if (builtinDrawableRes != null) {
                val bgImage = ImageView(appContext).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageResource(builtinDrawableRes)
                }
                container.addView(
                    bgImage,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }

            val dimAlphaInt = (snapshot.backgroundDimAlpha.coerceIn(0f, 0.85f) * 255).toInt()
            if (dimAlphaInt > 2) {
                val dimBase = if (snapshot.isDarkPalette) Color.BLACK else Color.WHITE
                val dimOverlay = View(appContext).apply {
                    setBackgroundColor(
                        Color.argb(dimAlphaInt, Color.red(dimBase), Color.green(dimBase), Color.blue(dimBase))
                    )
                }
                container.addView(
                    dimOverlay,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }

            val column = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(24), dp(56), dp(24), dp(36))
            }

            val clockView = TextView(appContext).apply {
                setTextColor(clockColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f)
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                gravity = Gravity.CENTER
            }

            val solarView = TextView(appContext).apply {
                setTextColor(solarColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(8))
            }

            val lunarPill = TextView(appContext).apply {
                setTextColor(lunarColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.argb(45, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                    setStroke(dp(1), Color.argb(110, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                }
            }

            val cardAlphaInt = (snapshot.cardOpacity.coerceIn(0.25f, 1.0f) * 255).toInt()
            val infoCard = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(16), dp(18), dp(16))
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.argb(cardAlphaInt, Color.red(cardColor), Color.green(cardColor), Color.blue(cardColor)))
                    setStroke(dp(1), Color.argb(100, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                }
            }
            val cardParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(28)
            }

            val canChiView = TextView(appContext).apply {
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }

            val detailsView = TextView(appContext).apply {
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(6), 0, dp(6))
            }

            val hoursView = TextView(appContext).apply {
                setTextColor(secondaryColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            }

            infoCard.addView(canChiView)
            infoCard.addView(detailsView)
            infoCard.addView(hoursView)

            val spacer = View(appContext)
            val spacerParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )

            val openAppButton = Button(appContext).apply {
                text = "Vào Lịch Vạn Niên"
                setTextColor(bgColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                isAllCaps = false
                setPadding(dp(22), dp(10), dp(22), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(24).toFloat()
                    setColor(accentColor)
                }
                setOnClickListener {
                    dismiss(appContext)
                    runCatching {
                        appContext.startActivity(
                            Intent(appContext, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                        )
                    }
                }
            }

            val swipeHint = TextView(appContext).apply {
                text = "⌃  Vuốt lên để thoát"
                setTextColor(secondaryColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, dp(4))
            }

            column.addView(clockView)
            column.addView(solarView)
            column.addView(lunarPill)
            // Clean standby: day details card is only shown inside the app

            val hasOwnerInfo = snapshot.showOwnerInfo &&
                (snapshot.ownerDisplayName.isNotBlank() || snapshot.ownerSubtitle.isNotBlank())
            val qrBitmap = VietQrGenerator.resolveQrBitmapFromSnapshot(snapshot, sizePx = 320)
            val hasQr = snapshot.showLockscreenQr && qrBitmap != null

            if (hasOwnerInfo || hasQr) {
                val ownerQrCard = LinearLayout(appContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat()
                        setColor(Color.argb(cardAlphaInt, Color.red(cardColor), Color.green(cardColor), Color.blue(cardColor)))
                        setStroke(dp(1), Color.argb(100, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                    }
                }
                val ownerQrParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(12)
                }

                val leftTextCol = LinearLayout(appContext).apply {
                    orientation = LinearLayout.VERTICAL
                }
                val leftParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    rightMargin = if (hasQr) dp(12) else 0
                }

                if (hasOwnerInfo) {
                    if (snapshot.ownerDisplayName.isNotBlank()) {
                        leftTextCol.addView(
                            TextView(appContext).apply {
                                text = snapshot.ownerDisplayName
                                setTextColor(accentColor)
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                                maxLines = 1
                            }
                        )
                    }
                    if (snapshot.ownerSubtitle.isNotBlank()) {
                        leftTextCol.addView(
                            TextView(appContext).apply {
                                text = snapshot.ownerSubtitle
                                setTextColor(textColor)
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                                maxLines = 2
                                setPadding(0, dp(2), 0, 0)
                            }
                        )
                    }
                }

                if (hasQr) {
                    val mode = QrSourceMode.fromId(snapshot.qrSourceModeId)
                    val qrLabel = if (mode == QrSourceMode.BANK_VIETQR) {
                        val bank = VietQrGenerator.bankByBin(snapshot.qrBankBin)
                        "${bank.shortName} • ${snapshot.qrBankAccount.trim()}"
                    } else {
                        "Mã QR cá nhân"
                    }
                    leftTextCol.addView(
                        TextView(appContext).apply {
                            text = qrLabel
                            setTextColor(textColor)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                            maxLines = 1
                            setPadding(0, if (hasOwnerInfo) dp(4) else 0, 0, 0)
                        }
                    )
                    if (mode == QrSourceMode.BANK_VIETQR && snapshot.qrAccountOwner.isNotBlank()) {
                        leftTextCol.addView(
                            TextView(appContext).apply {
                                text = snapshot.qrAccountOwner.trim().uppercase()
                                setTextColor(secondaryColor)
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                                maxLines = 1
                            }
                        )
                    }
                }

                ownerQrCard.addView(leftTextCol, leftParams)

                if (hasQr && qrBitmap != null) {
                    val qrFrame = FrameLayout(appContext).apply {
                        setPadding(dp(5), dp(5), dp(5), dp(5))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(10).toFloat()
                            setColor(Color.WHITE)
                            setStroke(dp(1), Color.argb(120, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
                        }
                    }
                    val qrImg = ImageView(appContext).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setImageBitmap(qrBitmap)
                    }
                    qrFrame.addView(
                        qrImg,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                    ownerQrCard.addView(
                        qrFrame,
                        LinearLayout.LayoutParams(dp(84), dp(84))
                    )
                }

                column.addView(ownerQrCard, ownerQrParams)
            }

            column.addView(spacer, spacerParams)
            column.addView(openAppButton)
            column.addView(swipeHint)

            container.addView(
                column,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )

            var touchStartY = 0f
            @SuppressLint("ClickableViewAccessibility")
            val swipeTouchListener = View.OnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touchStartY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val deltaY = (event.rawY - touchStartY).coerceAtMost(0f)
                        column.translationY = deltaY
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val deltaY = event.rawY - touchStartY
                        if (deltaY < -dp(80)) {
                            dismiss(appContext)
                        } else {
                            column.animate().translationY(0f).setDuration(180).start()
                        }
                        true
                    }
                    else -> false
                }
            }
            container.setOnTouchListener(swipeTouchListener)

            val updateClock = object : Runnable {
                override fun run() {
                    if (rootView == null) return
                    val now = ZonedDateTime.now(VietnameseLunarCalendar.VIETNAM_ZONE)
                    val today = now.toLocalDate()
                    val dayInfo = VietnameseLunarCalendar.getDayInfo(today, now.hour)

                    clockView.text = now.format(DateTimeFormatter.ofPattern("HH:mm"))
                    solarView.text = "${dayInfo.dayOfWeekLabel}, ${today.dayOfMonth} tháng ${today.monthValue}, ${today.year}"
                    lunarPill.text = "Âm lịch: ${dayInfo.lunarDate.day}/${dayInfo.lunarDate.month} " +
                        "${VietnameseLunarCalendar.lunarMonthVietnamese(dayInfo.lunarDate.month, dayInfo.lunarDate.isLeap)} • " +
                        "Năm ${dayInfo.yearCanChi}"

                    val kind = if (dayInfo.isHoangDaoDay) "Hoàng Đạo" else "Hắc Đạo"
                    canChiView.text = "Ngày ${dayInfo.dayCanChi} • $kind"
                    detailsView.text = "Tiết ${dayInfo.solarTerm.name} • Trực ${dayInfo.truc.name} • ${dayInfo.dayNapAm}"

                    val activeGood = dayInfo.auspiciousHours.firstOrNull { it.isCurrentHour }
                    hoursView.text = if (activeGood != null) {
                        "Đang trong giờ Hoàng Đạo: ${activeGood.chiName} (${activeGood.timeRangeLabel})"
                    } else {
                        "Giờ Hoàng Đạo: " + dayInfo.auspiciousHours.take(3).joinToString(", ") {
                            "${it.chiName} (${it.startHour}-${it.endHour}h)"
                        }
                    }

                    mainHandler.postDelayed(this, 1000L)
                }
            }

            val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                windowType,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            )

            runCatching {
                wm.addView(container, params)
                rootView = container
                clockTickRunnable = updateClock
                updateClock.run()
            }
        }
    }

    fun dismiss(context: Context) {
        val appContext = context.applicationContext
        val close = {
            clockTickRunnable?.let { mainHandler.removeCallbacks(it) }
            clockTickRunnable = null
            val existing = rootView
            rootView = null
            if (existing != null) {
                val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                runCatching { wm?.removeViewImmediate(existing) }
            }
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(close)
        } else {
            close()
        }
    }

    private fun decodeSampledBitmap(path: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        return runCatching {
            val file = File(path)
            if (!file.exists()) return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            var inSampleSize = 1
            if (options.outHeight > reqHeight || options.outWidth > reqWidth) {
                val halfHeight = options.outHeight / 2
                val halfWidth = options.outWidth / 2
                while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                    inSampleSize *= 2
                }
            }
            val decodeOptions = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
            BitmapFactory.decodeFile(path, decodeOptions)
        }.getOrNull()
    }
}
