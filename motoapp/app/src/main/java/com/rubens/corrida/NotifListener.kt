package com.rubens.corrida

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Lê as notificações dos apps de corrida (ofertas que chegam enquanto você está em outro app).
 * Se a oferta for boa e a opção estiver ligada, abre o app da oferta, mas nunca aceita.
 */
class NotifListener : NotificationListenerService() {

    override fun onListenerConnected() {
        Voice.init(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val app = appFromPackage(sbn.packageName) ?: return
        val ex = sbn.notification.extras
        val text = listOfNotNull(
            ex.getCharSequence(Notification.EXTRA_TITLE),
            ex.getCharSequence(Notification.EXTRA_TEXT),
            ex.getCharSequence(Notification.EXTRA_BIG_TEXT),
            ex.getCharSequence(Notification.EXTRA_SUB_TEXT),
        ).joinToString(" | ")
        if (text.isBlank()) return
        val result = handleOfferText(this, app, "notificação", text) ?: return
        if (result.second == Verdict.GOOD && Settings(this).bringToFront) {
            try { sbn.notification.contentIntent?.send() } catch (_: Exception) {}
        }
    }
}
