package com.rubens.corrida

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView

/**
 * Lê (sem clicar em nada) o texto das telas dos apps de corrida, detecta cards de oferta,
 * fala o resumo e mostra um balão colorido por cima da tela.
 */
class OfferReaderService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var banner: TextView? = null
    private var lastScan = 0L
    private val hideBanner = Runnable { removeBanner() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Voice.init(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val app = appFromPackage(event.packageName?.toString()) ?: return

        // notificações também chegam aqui (quando o listener de notificações não está ativo)
        if (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            val text = event.text.joinToString(" ")
            handleOfferText(this, app, "notificação", text)?.let { (_, v) -> showBanner(v) }
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastScan < 700) return   // a tela muda muito; lê no máximo ~1,5x por segundo
        lastScan = now

        val root = rootInActiveWindow ?: return
        val sb = StringBuilder()
        collect(root, sb, 0)
        val text = sb.toString()
        if (text.length < 8) return
        handleOfferText(this, app, "tela", text)?.let { (_, v) -> showBanner(v) }
    }

    private fun collect(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (node == null || depth > 40 || sb.length > 4000) return
        node.text?.let { if (it.isNotBlank()) sb.append(it).append(" | ") }
        node.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(" | ") }
        for (i in 0 until node.childCount) collect(node.getChild(i), sb, depth + 1)
    }

    private fun showBanner(v: Verdict) {
        if (!Settings(this).bannerOn) return
        val text = LastOffer.value?.first ?: return
        handler.post {
            removeBanner()
            val wm = getSystemService(WindowManager::class.java)
            val tv = TextView(this).apply {
                this.text = text
                textSize = 20f
                setTextColor(Color.WHITE)
                setPadding(40, 30, 40, 30)
                setBackgroundColor(
                    when (v) {
                        Verdict.GOOD -> Color.parseColor("#E62ECC71")
                        Verdict.MEH -> Color.parseColor("#E6D4A20C")
                        Verdict.BAD -> Color.parseColor("#E6E74C3C")
                        Verdict.UNKNOWN -> Color.parseColor("#E6555555")
                    }
                )
                setOnClickListener { removeBanner() }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP; y = 80 }
            try {
                wm.addView(tv, lp)
                banner = tv
                handler.postDelayed(hideBanner, 9000)
            } catch (_: Exception) {}
        }
    }

    private fun removeBanner() {
        handler.removeCallbacks(hideBanner)
        banner?.let { b -> try { getSystemService(WindowManager::class.java).removeView(b) } catch (_: Exception) {} }
        banner = null
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        removeBanner()
        super.onDestroy()
    }
}
