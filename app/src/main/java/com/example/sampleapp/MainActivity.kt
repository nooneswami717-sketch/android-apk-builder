package com.example.sampleapp

// Line 1 par APNE repo ki original "package ..." line hi rakhein!
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlin.math.hypot

class MainActivity : Activity() {
    private val port = 8772
    private val sendExec = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var running = true
    @Volatile private var targetIp = "192.168.1.10"
    @Volatile private var targetAddr: InetAddress? = null
    @Volatile private var sensitivity = 1.8f
    @Volatile private var lastPingSent = 0L

    private var udpSocket: DatagramSocket? = null
    private var statusText: TextView? = null
    private var isFullScreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("jarvis_remote", Context.MODE_PRIVATE)
        targetIp = prefs.getString("ip", "192.168.1.10") ?: "192.168.1.10"
        sensitivity = prefs.getFloat("sens", 1.8f)

        initUdp()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#050811"))
            setPadding(24, 32, 24, 24)
        }

        // Connection Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val ipInput = EditText(this).apply {
            setText(targetIp)
            hint = "PC IP (e.g. 192.168.1.5)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(24, 18, 24, 18)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 12
            }
        }
        val btnConnect = Button(this).apply {
            text = "CONNECT"
            setTextColor(Color.parseColor("#05101C"))
            setBackgroundColor(Color.parseColor("#22D3EE"))
        }
        val btnFs = Button(this).apply {
            text = "FULL"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E293B"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = 8 }
        }
        topBar.addView(ipInput)
        topBar.addView(btnConnect)
        topBar.addView(btnFs)

        statusText = TextView(this).apply {
            text = "DISCONNECTED  |  Tap CONNECT after starting jarvis_udp_mouse.py"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            setPadding(8, 12, 8, 12)
        }

        // Full Native Touchpad Surface
        val padFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B1120"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply {
                topMargin = 10
                bottomMargin = 16
            }
        }
        val padHint = TextView(this).apply {
            text = "JARVIS UDP TRACKPAD\n1 Finger: Move  •  Tap: Left Click\nHold+Move: Drag  •  2 Fingers: R-Click / Scroll"
            setTextColor(Color.parseColor("#475569"))
            textSize = 13f
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        padFrame.addView(padHint)

        // Tactile Mouse Buttons Row
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun makeBtn(label: String, weight: Float, onClick: () -> Unit): Button {
            return Button(this).apply {
                text = label
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#1E293B"))
                layoutParams = LinearLayout.LayoutParams(0, 130, weight).apply {
                    setMargins(6, 0, 6, 0)
                }
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onClick()
                }
            }
        }
        btnRow.addView(makeBtn("LEFT", 1.3f) { sendUdp("C L") })
        btnRow.addView(makeBtn("MID", 0.8f) { sendUdp("C M") })
        btnRow.addView(makeBtn("RIGHT", 1.3f) { sendUdp("C R") })

        // Quick Keys Row
        val keyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 12 }
        }
        keyRow.addView(makeBtn("ESC", 1f) { sendUdp("K ESC") })
        keyRow.addView(makeBtn("PLAY", 1f) { sendUdp("K PLAY") })
        keyRow.addView(makeBtn("VOL-", 1f) { sendUdp("K VOL_DN") })
        keyRow.addView(makeBtn("VOL+", 1f) { sendUdp("K VOL_UP") })
        keyRow.addView(makeBtn("F11", 1f) { sendUdp("K F11") })

        // Sensitivity Slider
        val sensLabel = TextView(this).apply {
            text = "Speed: ${"%.1f".format(sensitivity)}x"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            setPadding(8, 12, 8, 4)
        }
        val seek = SeekBar(this).apply {
            max = 25
            progress = ((sensitivity - 0.7f) * 10f).toInt().coerceIn(0, 25)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    sensitivity = 0.7f + p / 10f
                    sensLabel.text = "Speed: ${"%.1f".format(sensitivity)}x"
                    prefs.edit().putFloat("sens", sensitivity).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }

        root.addView(topBar)
        root.addView(statusText)
        root.addView(padFrame)
        root.addView(btnRow)
        root.addView(keyRow)
        root.addView(sensLabel)
        root.addView(seek)
        setContentView(root)

        btnConnect.setOnClickListener {
            val newIp = ipInput.text.toString().trim()
            if (newIp.isNotEmpty()) {
                targetIp = newIp
                prefs.edit().putString("ip", newIp).apply()
                resolveAndPing()
            }
        }
        btnFs.setOnClickListener {
            isFullScreen = !isFullScreen
            topBar.visibility = if (isFullScreen) View.GONE else View.VISIBLE
            keyRow.visibility = if (isFullScreen) View.GONE else View.VISIBLE
            sensLabel.visibility = if (isFullScreen) View.GONE else View.VISIBLE
            seek.visibility = if (isFullScreen) View.GONE else View.VISIBLE
            applyImmersive(isFullScreen)
        }

        // Native Multi-Touch MotionEvent Batching
        var lx = 0f; var ly = 0f; var x0 = 0f; var y0 = 0f
        var t0 = 0L; var lastTapT = 0L
        var maxPointers = 0; var moved = false; var dragging = false; var scrollAcc = 0f

        padFrame.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val now = System.currentTimeMillis()
                    maxPointers = 1; moved = false; scrollAcc = 0f
                    x0 = ev.x; y0 = ev.y; lx = ev.x; ly = ev.y; t0 = now
                    if (now - lastTapT < 230L) {
                        dragging = true
                        sendUdp("D L")
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    maxPointers = maxOf(maxPointers, ev.pointerCount)
                    if (dragging) { sendUdp("U L"); dragging = false }
                    if (ev.pointerCount >= 2) {
                        ly = (ev.getY(0) + ev.getY(1)) / 2f
                        scrollAcc = 0f
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (ev.pointerCount == 1 && maxPointers == 1) {
                        var dx = 0f; var dy = 0f
                        for (h in 0 until ev.historySize) {
                            dx += ev.getHistoricalX(0, h) - lx
                            dy += ev.getHistoricalY(0, h) - ly
                            lx = ev.getHistoricalX(0, h)
                            ly = ev.getHistoricalY(0, h)
                        }
                        dx += ev.x - lx
                        dy += ev.y - ly
                        lx = ev.x; ly = ev.y
                        if (hypot(ev.x - x0, ev.y - y0) > 10f) moved = true
                        val sx = (dx * sensitivity)
                        val sy = (dy * sensitivity)
                        if (kotlin.math.abs(sx) >= 0.4f || kotlin.math.abs(sy) >= 0.4f) {
                            sendUdp("M ${"%.1f".format(sx)} ${"%.1f".format(sy)}")
                        }
                    } else if (ev.pointerCount >= 2) {
                        val my = (ev.getY(0) + ev.getY(1)) / 2f
                        val dy = my - ly
                        if (kotlin.math.abs(dy) > 2f) moved = true
                        scrollAcc += dy * 4.0f
                        if (kotlin.math.abs(scrollAcc) >= 24f) {
                            sendUdp("S ${scrollAcc.toInt()}")
                            scrollAcc = 0f
                        }
                        ly = my
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val dt = System.currentTimeMillis() - t0
                    when {
                        dragging -> { sendUdp("U L"); dragging = false }
                        maxPointers >= 2 && !moved && dt < 280L -> {
                            sendUdp("C R")
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        }
                        maxPointers == 1 && !moved && dt < 230L -> {
                            sendUdp("C L")
                            lastTapT = System.currentTimeMillis()
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        }
                    }
                    maxPointers = 0
                }
            }
            true
        }

        resolveAndPing()
    }

    private fun initUdp() {
        try {
            udpSocket = DatagramSocket().apply { soTimeout = 1500 }
        } catch (_: Exception) {}
        Thread {
            val buf = ByteArray(64)
            while (running) {
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    udpSocket?.receive(pkt) ?: break
                    val msg = String(pkt.data, 0, pkt.length)
                    if (msg.startsWith("PONG")) {
                        val rtt = System.currentTimeMillis() - lastPingSent
                        mainHandler.post {
                            statusText?.text = "LIVE (UDP)  |  $targetIp:$port  |  ${rtt}ms"
                            statusText?.setTextColor(Color.parseColor("#10B981"))
                        }
                    }
                } catch (_: Exception) {}
            }
        }.start()
    }

    private fun resolveAndPing() {
        sendExec.execute {
            try {
                targetAddr = InetAddress.getByName(targetIp)
                lastPingSent = System.currentTimeMillis()
                val bytes = "PING".toByteArray()
                val addr = targetAddr ?: return@execute
                udpSocket?.send(DatagramPacket(bytes, bytes.size, addr, port))
            } catch (_: Exception) {
                mainHandler.post {
                    statusText?.text = "CHECK IP / FIREWALL  |  $targetIp:$port"
                    statusText?.setTextColor(Color.parseColor("#EF4444"))
                }
            }
        }
    }

    private fun sendUdp(cmd: String) {
        val addr = targetAddr ?: return
        sendExec.execute {
            try {
                val bytes = cmd.toByteArray()
                udpSocket?.send(DatagramPacket(bytes, bytes.size, addr, port))
            } catch (_: Exception) {}
        }
    }

    private fun applyImmersive(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                if (on) {
                    it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    it.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                }
            }
        }
    }

    override fun onDestroy() {
        running = false
        udpSocket?.close()
        sendExec.shutdownNow()
        super.onDestroy()
    }
}
