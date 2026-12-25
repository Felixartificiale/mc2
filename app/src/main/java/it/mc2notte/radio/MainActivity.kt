package it.mc2notte.radio

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var mainScroll: View
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var btnPlay: FrameLayout
    private lateinit var playIcon: ImageView
    private lateinit var countdownBanner: TextView

    private lateinit var volReadout: TextView
    private lateinit var modeWhisper: TextView
    private lateinit var modeNormal: TextView
    private lateinit var btnVolDown: TextView
    private lateinit var btnVolUp: TextView
    private lateinit var volSeekBar: SeekBar
    private lateinit var scaleMin: TextView
    private lateinit var scaleMid: TextView
    private lateinit var scaleMax: TextView

    private lateinit var timerEndClock: TextView
    private lateinit var timerActionRow: LinearLayout
    private lateinit var btnAdd15: TextView
    private lateinit var btnCancelTimer: TextView
    private lateinit var presetViews: Map<Int, TextView>
    private lateinit var fadeViews: Map<Int, TextView>

    private lateinit var curtainOverlay: FrameLayout
    private lateinit var curtainTime: TextView
    private lateinit var curtainSub: TextView

    private val uiHandler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.ITALY)
    private var ignoreSeekChange = false
    private var latestSnap: RadioSnapshot = RadioState.current

    private val stateListener: (RadioSnapshot) -> Unit = { snap ->
        latestSnap = snap
        renderState(snap)
    }

    private val clockTick = object : Runnable {
        override fun run() {
            updateCountdownAndClock()
            uiHandler.postDelayed(this, 1000L)
        }
    }

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* ok either way */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        bindViews()
        applyEdgeToEdgeInsets()
        wireEvents()
        syncVolumeUI()
        syncFadeUI()
        requestNotificationPermissionIfNeeded()
    }

    override fun onStart() {
        super.onStart()
        RadioState.addListener(stateListener)
        uiHandler.post(clockTick)
    }

    override fun onStop() {
        RadioState.removeListener(stateListener)
        uiHandler.removeCallbacks(clockTick)
        super.onStop()
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.rootContainer)
        mainScroll = findViewById(R.id.mainScroll)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        btnPlay = findViewById(R.id.btnPlay)
        playIcon = findViewById(R.id.playIcon)
        countdownBanner = findViewById(R.id.countdownBanner)

        volReadout = findViewById(R.id.volReadout)
        modeWhisper = findViewById(R.id.modeWhisper)
        modeNormal = findViewById(R.id.modeNormal)
        btnVolDown = findViewById(R.id.btnVolDown)
        btnVolUp = findViewById(R.id.btnVolUp)
        volSeekBar = findViewById(R.id.volSeekBar)
        scaleMin = findViewById(R.id.scaleMin)
        scaleMid = findViewById(R.id.scaleMid)
        scaleMax = findViewById(R.id.scaleMax)

        timerEndClock = findViewById(R.id.timerEndClock)
        timerActionRow = findViewById(R.id.timerActionRow)
        btnAdd15 = findViewById(R.id.btnAdd15)
        btnCancelTimer = findViewById(R.id.btnCancelTimer)

        presetViews = mapOf(
            15 to findViewById(R.id.preset15),
            30 to findViewById(R.id.preset30),
            45 to findViewById(R.id.preset45),
            60 to findViewById(R.id.preset60),
            90 to findViewById(R.id.preset90)
        )

        fadeViews = mapOf(
            0 to findViewById(R.id.fade0),
            2 to findViewById(R.id.fade2),
            5 to findViewById(R.id.fade5)
        )

        curtainOverlay = findViewById(R.id.curtainOverlay)
        curtainTime = findViewById(R.id.curtainTime)
        curtainSub = findViewById(R.id.curtainSub)
    }

    private fun applyEdgeToEdgeInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            mainScroll.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            curtainOverlay.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun wireEvents() {
        btnPlay.setOnClickListener {
            if (latestSnap.wantPlaying) {
                sendServiceAction(RadioService.ACTION_STOP)
            } else {
                sendServiceAction(RadioService.ACTION_PLAY)
            }
        }

        modeWhisper.setOnClickListener {
            Prefs.setWhisperMode(this, true)
            if (Prefs.getBaseVolume(this) > 0.10f) {
                Prefs.setBaseVolume(this, 0.03f)
            }
            syncVolumeUI()
            sendServiceAction(RadioService.ACTION_UPDATE_VOLUME)
        }

        modeNormal.setOnClickListener {
            Prefs.setWhisperMode(this, false)
            syncVolumeUI()
            sendServiceAction(RadioService.ACTION_UPDATE_VOLUME)
        }

        volSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || ignoreSeekChange) return
                val v = sliderToVolume(progress)
                Prefs.setBaseVolume(this@MainActivity, v)
                updateVolumeReadout(v)
                sendServiceAction(RadioService.ACTION_UPDATE_VOLUME)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnVolDown.setOnClickListener {
            val whisper = Prefs.isWhisperMode(this)
            val step = if (whisper) 0.002f else 0.02f
            val next = (Prefs.getBaseVolume(this) - step).coerceAtLeast(0f)
            Prefs.setBaseVolume(this, next)
            syncVolumeUI()
            sendServiceAction(RadioService.ACTION_UPDATE_VOLUME)
        }

        btnVolUp.setOnClickListener {
            val whisper = Prefs.isWhisperMode(this)
            val maxV = if (whisper) 0.10f else 1.0f
            val step = if (whisper) 0.002f else 0.02f
            val next = (Prefs.getBaseVolume(this) + step).coerceAtMost(maxV)
            Prefs.setBaseVolume(this, next)
            syncVolumeUI()
            sendServiceAction(RadioService.ACTION_UPDATE_VOLUME)
        }

        for ((mins, view) in presetViews) {
            view.setOnClickListener {
                if (latestSnap.activePresetMin == mins && latestSnap.timerEndAt > 0L) {
                    sendServiceAction(RadioService.ACTION_CANCEL_TIMER)
                } else {
                    sendServiceAction(RadioService.ACTION_SET_TIMER, mins)
                }
            }
        }

        btnAdd15.setOnClickListener {
            sendServiceAction(RadioService.ACTION_ADD_TIME, 15)
        }

        btnCancelTimer.setOnClickListener {
            sendServiceAction(RadioService.ACTION_CANCEL_TIMER)
        }

        for ((mins, view) in fadeViews) {
            view.setOnClickListener {
                Prefs.setFadeMinutes(this, mins)
                syncFadeUI()
                sendServiceAction(RadioService.ACTION_UPDATE_VOLUME)
            }
        }

        findViewById<ImageButton>(R.id.btnCurtain).setOnClickListener {
            openCurtain()
        }

        curtainOverlay.setOnClickListener {
            closeCurtain()
        }

        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            showSettingsDialog()
        }
    }

    private fun openCurtain() {
        updateCountdownAndClock()
        curtainOverlay.visibility = View.VISIBLE
        val lp = window.attributes
        lp.screenBrightness = 0.01f
        window.attributes = lp
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun closeCurtain() {
        curtainOverlay.visibility = View.GONE
        val lp = window.attributes
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun showSettingsDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)
        val editUrl = view.findViewById<EditText>(R.id.editStreamUrl)
        val chkReconnect = view.findViewById<CheckBox>(R.id.chkReconnect)
        val btnBattery = view.findViewById<TextView>(R.id.btnBatterySettings)

        editUrl.setText(Prefs.getStreamUrl(this))
        chkReconnect.isChecked = Prefs.isAutoReconnect(this)

        btnBattery.setOnClickListener {
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
                startActivity(intent)
            } catch (_: Exception) {}
        }

        AlertDialog.Builder(this)
            .setTitle("Impostazioni MC2 Notte")
            .setView(view)
            .setPositiveButton("Salva") { _, _ ->
                val url = editUrl.text.toString().trim()
                if (url.isNotEmpty()) {
                    val changed = url != Prefs.getStreamUrl(this)
                    Prefs.setStreamUrl(this, url)
                    if (changed && latestSnap.wantPlaying) {
                        sendServiceAction(RadioService.ACTION_RELOAD_STREAM)
                    }
                }
                Prefs.setAutoReconnect(this, chkReconnect.isChecked)
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun sendServiceAction(action: String, minutes: Int? = null) {
        val intent = Intent(this, RadioService::class.java).apply {
            this.action = action
            if (minutes != null) putExtra(RadioService.EXTRA_MINUTES, minutes)
        }
        startService(intent)
    }

    private fun renderState(snap: RadioSnapshot) {
        statusText.text = snap.statusText

        val dotColorRes = when (snap.status) {
            PlaybackStatus.PLAYING -> R.color.accent
            PlaybackStatus.CONNECTING, PlaybackStatus.RECONNECTING -> R.color.warn
            PlaybackStatus.ERROR -> R.color.danger
            PlaybackStatus.IDLE, PlaybackStatus.TIMER_STOPPED -> R.color.text_faint
        }
        (statusDot.background as? GradientDrawable)?.setColor(
            ContextCompat.getColor(this, dotColorRes)
        )

        btnPlay.setBackgroundResource(
            if (snap.wantPlaying) R.drawable.bg_play_active else R.drawable.bg_play_idle
        )
        playIcon.setImageResource(
            if (snap.wantPlaying) R.drawable.ic_stop else R.drawable.ic_play
        )

        for ((mins, view) in presetViews) {
            val active = snap.timerEndAt > 0L && snap.activePresetMin == mins
            view.setBackgroundResource(if (active) R.drawable.bg_btn_active else R.drawable.bg_btn_idle)
            view.setTextColor(
                ContextCompat.getColor(this, if (active) R.color.accent else R.color.text_primary)
            )
        }

        updateVolumeReadout(Prefs.getBaseVolume(this))
        updateCountdownAndClock()
    }

    private fun updateCountdownAndClock() {
        curtainTime.text = timeFmt.format(Date())

        val endAt = latestSnap.timerEndAt
        if (endAt <= 0L) {
            countdownBanner.visibility = View.GONE
            timerActionRow.visibility = View.GONE
            timerEndClock.text = "Spento"
            curtainSub.text = if (latestSnap.wantPlaying) "In onda" else "In pausa"
            return
        }

        val remMs = (endAt - System.currentTimeMillis()).coerceAtLeast(0L)
        if (remMs == 0L) {
            countdownBanner.visibility = View.GONE
            return
        }

        val remStr = formatRemaining(remMs)
        val fadeSuffix = if (latestSnap.fading) " · dissolvenza" else ""
        countdownBanner.visibility = View.VISIBLE
        countdownBanner.text = "$remStr$fadeSuffix"
        countdownBanner.setTextColor(
            ContextCompat.getColor(this, if (latestSnap.fading) R.color.warn else R.color.accent)
        )

        timerActionRow.visibility = View.VISIBLE
        timerEndClock.text = "Stop alle ${timeFmt.format(Date(endAt))}"
        curtainSub.text = "Stop tra $remStr"
    }

    private fun syncVolumeUI() {
        val whisper = Prefs.isWhisperMode(this)
        modeWhisper.setBackgroundResource(if (whisper) R.drawable.bg_btn_active else 0)
        modeWhisper.setTextColor(
            ContextCompat.getColor(this, if (whisper) R.color.text_primary else R.color.text_dim)
        )
        modeNormal.setBackgroundResource(if (!whisper) R.drawable.bg_btn_active else 0)
        modeNormal.setTextColor(
            ContextCompat.getColor(this, if (!whisper) R.color.text_primary else R.color.text_dim)
        )

        scaleMin.text = if (whisper) "0.1%" else "0%"
        scaleMid.text = if (whisper) "1.0%" else "25%"
        scaleMax.text = if (whisper) "10%" else "100%"

        val vol = Prefs.getBaseVolume(this)
        ignoreSeekChange = true
        volSeekBar.progress = volumeToSlider(vol)
        ignoreSeekChange = false
        updateVolumeReadout(vol)
    }

    private fun updateVolumeReadout(baseVol: Float) {
        val txt = formatPct(baseVol)
        volReadout.text = if (latestSnap.fading && latestSnap.wantPlaying) {
            "$txt → ${formatPct(latestSnap.effectiveVolume)}"
        } else {
            txt
        }
    }

    private fun syncFadeUI() {
        val selected = Prefs.getFadeMinutes(this)
        for ((mins, view) in fadeViews) {
            val active = mins == selected
            view.setBackgroundResource(if (active) R.drawable.bg_btn_active else R.drawable.bg_btn_idle)
            view.setTextColor(
                ContextCompat.getColor(this, if (active) R.color.accent else R.color.text_dim)
            )
        }
    }

    private fun sliderToVolume(pos: Int): Float {
        val t = (pos / 1000.0).coerceIn(0.0, 1.0)
        return if (Prefs.isWhisperMode(this)) {
            if (t == 0.0) 0f
            else {
                val minV = 0.001
                val maxV = 0.10
                (minV * (maxV / minV).pow(t)).toFloat()
            }
        } else {
            (t * t).toFloat()
        }
    }

    private fun volumeToSlider(v: Float): Int {
        val c = v.toDouble().coerceIn(0.0, 1.0)
        return if (Prefs.isWhisperMode(this)) {
            val minV = 0.001
            val maxV = 0.10
            when {
                c <= minV -> 0
                c >= maxV -> 1000
                else -> (1000.0 * (ln(c / minV) / ln(maxV / minV))).roundToInt()
            }
        } else {
            (1000.0 * sqrt(c)).roundToInt()
        }
    }

    private fun formatPct(v: Float): String {
        val pct = v * 100f
        return when {
            pct <= 0.001f -> "0%"
            pct < 1f -> String.format(Locale.US, "%.2f", pct).trimEnd('0').trimEnd('.') + "%"
            pct < 10f -> String.format(Locale.US, "%.1f", pct) + "%"
            else -> "${pct.roundToInt()}%"
        }
    }

    private fun formatRemaining(ms: Long): String {
        val totalSec = ((ms + 999L) / 1000L).toInt()
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
