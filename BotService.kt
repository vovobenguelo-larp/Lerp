package com.bolinha.bot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class BotService : AccessibilityService() {

    private class Frame(val px: IntArray, val w: Int, val h: Int)

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var worker: Thread? = null
    private var wm: WindowManager? = null
    private var tv: TextView? = null
    private var lastShot = 0L

    private var multi = false
    private var moveGap = 330L
    private val tapGap = 90L

    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        addOverlay()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { running = false }

    override fun onDestroy() {
        running = false
        try { tv?.let { wm?.removeView(it) } } catch (_: Exception) {}
        super.onDestroy()
    }

    // ---------- botão flutuante ----------
    private fun addOverlay() {
        val view = TextView(this).apply {
            text = "▶ JOGAR"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(36, 22, 36, 22)
            background = GradientDrawable().apply {
                setColor(0xDD2E7D32.toInt()); cornerRadius = 48f
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 16; y = 330 }

        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx; val dy = e.rawY - sy
                    if (abs(dx) > 15 || abs(dy) > 15) moved = true
                    if (moved) { lp.x = ox + dx.toInt(); lp.y = oy + dy.toInt(); wm?.updateViewLayout(view, lp) }
                }
                MotionEvent.ACTION_UP -> if (!moved) toggle()
            }
            true
        }
        tv = view
        wm?.addView(view, lp)
    }

    private fun setLabel(t: String, on: Boolean) {
        main.post {
            tv?.text = t
            (tv?.background as? GradientDrawable)?.setColor(if (on) 0xDDC62828.toInt() else 0xDD2E7D32.toInt())
        }
    }

    private fun toggle() {
        if (running) {
            running = false
            setLabel("▶ JOGAR", false)
        } else {
            running = true
            setLabel("■ PARAR", true)
            worker = Thread { try { loop() } catch (e: Exception) { running = false; setLabel("▶ JOGAR", false) } }
            worker!!.start()
        }
    }

    // ---------- captura e toques ----------
    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }

    private fun grab(): Frame? {
        repeat(4) {
            val wait = 360 - (System.currentTimeMillis() - lastShot)
            if (wait > 0) sleep(wait)
            lastShot = System.currentTimeMillis()
            var bmp: Bitmap? = null
            val latch = CountDownLatch(1)
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    try {
                        val hb = r.hardwareBuffer
                        val hw = Bitmap.wrapHardwareBuffer(hb, r.colorSpace)
                        bmp = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                        hb.close()
                    } catch (_: Exception) {}
                    latch.countDown()
                }
                override fun onFailure(errorCode: Int) { latch.countDown() }
            })
            latch.await(3, TimeUnit.SECONDS)
            val b = bmp
            if (b != null) {
                val px = IntArray(b.width * b.height)
                b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                val f = Frame(px, b.width, b.height)
                b.recycle()
                return f
            }
            sleep(300)
        }
        return null
    }

    private fun tap(x: Float, y: Float): Boolean {
        val p = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 45)).build()
        val latch = CountDownLatch(1)
        var ok = false
        val accepted = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)
        if (!accepted) return false
        latch.await(2, TimeUnit.SECONDS)
        return ok
    }

    private fun canon(s: Array<IntArray>): String {
        val map = HashMap<Int, Int>()
        val sb = StringBuilder()
        for (t in s) {
            for (x in t) {
                if (x < 0) sb.append('?') else sb.append(map.getOrPut(x) { map.size }).append(',')
            }
            sb.append('|')
        }
        return sb.toString()
    }

    /** Lê o tabuleiro duas vezes seguidas até ficar igual (espera as animações acabarem). */
    private fun stableBoard(first: Frame): Board? {
        var prev = Vision.readBoard(first.px, first.w, first.h) ?: return null
        repeat(5) {
            if (!running) return null
            val f = grab() ?: return null
            val cur = Vision.readBoard(f.px, f.w, f.h) ?: return null
            if (canon(cur.state) == canon(prev.state)) return cur
            prev = cur
        }
        return prev
    }

    // ---------- laço principal ----------
    private fun loop() {
        var noScreen = 0
        var stuck = 0
        var okStreak = 0
        var predS: String? = null
        var predM: String? = null
        var predActive = false

        while (running) {
            val frame = grab()
            if (frame == null) { sleep(400); continue }

            val btn = Vision.findButton(frame.px, frame.w, frame.h)
            if (btn != null) {
                setLabel("■ botão…", true)
                // Nível Especial: toca em "Pular" (dourado, abaixo do "Jogar") em vez de jogar
                val skip = Vision.findButton(frame.px, frame.w, frame.h, true)
                if (skip != null && skip[1] > btn[1]) tap(skip[0], skip[1]) else tap(btn[0], btn[1])
                predActive = false
                noScreen = 0
                sleep(1400)
                continue
            }

            val board = stableBoard(frame)
            if (board == null) {
                noScreen++
                if (noScreen >= 14) { performGlobalAction(GLOBAL_ACTION_BACK); noScreen = 0 }
                sleep(500)
                continue
            }
            noScreen = 0
            val hasUnknown = board.state.any { t -> t.any { it < 0 } }

            if (predActive) {
                predActive = false
                val o = canon(board.state)
                val good = when {
                    o == predS && o != predM -> { multi = false; true }
                    o == predM && o != predS -> { multi = true; true }
                    o == predS -> true
                    else -> false
                }
                if (good) {
                    okStreak++
                    if (okStreak >= 3) { moveGap = max(220L, moveGap - 30); okStreak = 0 }
                } else {
                    okStreak = 0
                    moveGap = min(800L, moveGap + 150)
                }
            }

            val plan = Solver.plan(board.state, board.caps, multi)
            if (plan.isEmpty()) {
                stuck++
                setLabel("■ sem jogada ($stuck)", true)
                sleep(900)
                continue
            }
            stuck = 0
            setLabel("■ jogando…", true)

            val chunk = plan.take(14)
            var s1 = board.state
            var s2 = board.state
            for (m in chunk) {
                s1 = Solver.apply(s1, board.caps, m[0], m[1], false)
                s2 = Solver.apply(s2, board.caps, m[0], m[1], true)
            }
            for (m in chunk) {
                if (!running) break
                tap(board.xs[m[0]], board.ys[m[0]])
                sleep(tapGap)
                tap(board.xs[m[1]], board.ys[m[1]])
                sleep(moveGap)
            }
            if (!hasUnknown) {
                predS = canon(s1); predM = canon(s2); predActive = true
            }
        }
    }
}
