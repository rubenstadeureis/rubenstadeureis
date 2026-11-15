package com.rubens.corrida

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Identifica o app de corrida pelo nome do pacote. */
fun appFromPackage(pkg: String?): String? {
    val p = pkg?.lowercase() ?: return null
    return when {
        "ifood" in p -> "iFood"
        "keeta" in p -> "Keeta"
        "ubercab" in p || "uber.driver" in p -> "Uber"
        "app99" in p || "taxis99" in p || "com.didiglobal.driver" in p || "didi" in p -> "99"
        else -> null
    }
}

data class Offer(
    val app: String,
    val value: Double,
    val km: Double?,
    val minutes: Int?,
) {
    val grossPerKm get() = km?.takeIf { it > 0.2 }?.let { value / it }
}

enum class Verdict { GOOD, MEH, BAD, UNKNOWN }

object OfferParser {
    private val money = Regex("""R\$\s?(\d{1,4}(?:[.,]\d{2})?)""")
    private val kmRx = Regex("""(\d{1,3}(?:[.,]\d{1,2})?)\s?km\b""", RegexOption.IGNORE_CASE)
    private val metersRx = Regex("""(\d{2,4})\s?m\b""")
    private val minRx = Regex("""(\d{1,3})\s?min""", RegexOption.IGNORE_CASE)

    private fun d(s: String) = s.replace(",", ".").toDoubleOrNull()

    /**
     * Heurística genérica: pega o maior valor em R$ do texto e soma as distâncias encontradas
     * (normalmente "até a coleta" + "viagem"). Funciona pra maioria dos cards de oferta;
     * as capturas brutas ficam salvas pra calibrar por app depois.
     */
    fun parse(app: String, text: String): Offer? {
        val values = money.findAll(text).mapNotNull { d(it.groupValues[1]) }.filter { it in 2.0..500.0 }.toList()
        if (values.isEmpty()) return null
        val kms = kmRx.findAll(text).mapNotNull { d(it.groupValues[1]) }.filter { it in 0.05..150.0 }.toList()
        // distâncias em metros (ex.: "800 m de você"), só se não forem parte de "min"
        val meters = metersRx.findAll(text).mapNotNull { d(it.groupValues[1]) }.filter { it in 50.0..999.0 }.map { it / 1000 }.toList()
        val totalKm = (kms + meters).takeIf { it.isNotEmpty() }?.sum()
        val mins = minRx.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 1..240 }.toList()
        // sem distância nem tempo, provavelmente é tela de ganhos e não oferta
        if (totalKm == null && mins.isEmpty()) return null
        return Offer(app, values.max(), totalKm, mins.takeIf { it.isNotEmpty() }?.sum())
    }

    fun evaluate(o: Offer, s: Settings): Pair<Verdict, Double?> {
        val km = o.km ?: return Verdict.UNKNOWN to null
        if (km < 0.2) return Verdict.UNKNOWN to null
        val costPerKm = s.fuelPrice / s.kmPerLiter.coerceAtLeast(1.0) + s.maintPerKm
        val netPerKm = (o.value - km * costPerKm) / km
        val min = s.minPerKm
        val v = when {
            netPerKm >= min -> Verdict.GOOD
            netPerKm >= min * 0.75 -> Verdict.MEH
            else -> Verdict.BAD
        }
        return v to netPerKm
    }

    fun spoken(o: Offer, v: Verdict, netPerKm: Double?): String {
        val sb = StringBuilder(o.app).append(". ")
        sb.append(speakMoney(o.value)).append(". ")
        o.km?.let { sb.append(num(it, 1).replace(",0", "")).append(" quilômetros. ") }
        o.minutes?.let { sb.append("$it minutos. ") }
        netPerKm?.let { sb.append("Líquido ").append(speakMoney(it)).append(" por quilômetro. ") }
        sb.append(
            when (v) {
                Verdict.GOOD -> "Compensa."
                Verdict.MEH -> "Mais ou menos."
                Verdict.BAD -> "Não compensa."
                Verdict.UNKNOWN -> "Sem distância pra calcular."
            }
        )
        return sb.toString()
    }

    private fun speakMoney(v: Double): String {
        val reais = v.toInt()
        val cents = Math.round((v - reais) * 100).toInt()
        return if (cents == 0) "$reais reais" else "$reais e $cents"
    }

    fun summary(o: Offer, v: Verdict, netPerKm: Double?): String =
        "${o.app} ${money(o.value)}" +
            (o.km?.let { " · ${num(it)} km" } ?: "") +
            (o.minutes?.let { " · $it min" } ?: "") +
            (netPerKm?.let { " · líq ${money(it)}/km" } ?: "") +
            " → " + when (v) { Verdict.GOOD -> "COMPENSA"; Verdict.MEH -> "MAIS OU MENOS"; Verdict.BAD -> "NÃO COMPENSA"; Verdict.UNKNOWN -> "?" }
}

/** Fala em português usando o TTS do Android. */
object Voice {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    fun init(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                ready = true
                pending?.let { speak(it) }
                pending = null
            }
        }
    }

    fun speak(text: String) {
        val t = tts
        if (t == null || !ready) { pending = text; return }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "offer")
    }
}

/**
 * Evita repetir o mesmo aviso: a tela de oferta dispara vários eventos seguidos.
 */
object OfferDedup {
    private var lastKey = ""
    private var lastTs = 0L

    @Synchronized
    fun isNew(o: Offer): Boolean {
        val key = "${o.app}|${o.value}|${o.km}"
        val now = System.currentTimeMillis()
        if (key == lastKey && now - lastTs < 45_000) return false
        lastKey = key; lastTs = now
        return true
    }
}

/** Fluxo comum: avalia, registra, fala. Retorna o veredito (ou null se não for oferta nova). */
private val acceptRx = Regex("aceit|accept|recus|ignorar|toque para|nova corrida|nova entrega|novo pedido", RegexOption.IGNORE_CASE)

fun handleOfferText(ctx: Context, app: String, source: String, text: String): Pair<Offer, Verdict>? {
    // na leitura de tela, só considera oferta se houver um botão/texto de aceitar ou recusar;
    // evita falar toda vez que você abre a tela de ganhos
    if (source == "tela" && !acceptRx.containsMatchIn(text)) return null
    val o = OfferParser.parse(app, text) ?: return null
    if (!OfferDedup.isNew(o)) return null
    val s = Settings(ctx)
    val (v, netPerKm) = OfferParser.evaluate(o, s)
    val summary = OfferParser.summary(o, v, netPerKm)
    Db.get(ctx).addCapture(System.currentTimeMillis(), app, source, text, summary)
    LastOffer.value = summary to v
    if (s.voiceOn) { Voice.init(ctx); Voice.speak(OfferParser.spoken(o, v, netPerKm)) }
    return o to v
}

object LastOffer {
    @Volatile var value: Pair<String, Verdict>? = null
}
