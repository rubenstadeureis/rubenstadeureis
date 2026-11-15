package com.rubens.corrida

import android.content.Context
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale

class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var kmPerLiter: Double
        get() = p.getFloat("kmPerLiter", 35f).toDouble()
        set(v) = p.edit().putFloat("kmPerLiter", v.toFloat()).apply()
    var fuelPrice: Double
        get() = p.getFloat("fuelPrice", 6.2f).toDouble()
        set(v) = p.edit().putFloat("fuelPrice", v.toFloat()).apply()
    /** desgaste da moto (óleo, pneu, relação, revisão) em R$ por km */
    var maintPerKm: Double
        get() = p.getFloat("maintPerKm", 0.12f).toDouble()
        set(v) = p.edit().putFloat("maintPerKm", v.toFloat()).apply()
    var dailyGoal: Double
        get() = p.getFloat("dailyGoal", 200f).toDouble()
        set(v) = p.edit().putFloat("dailyGoal", v.toFloat()).apply()
    var minPerKm: Double
        get() = p.getFloat("minPerKm", 1.5f).toDouble()
        set(v) = p.edit().putFloat("minPerKm", v.toFloat()).apply()

    /** leitor de ofertas */
    var voiceOn: Boolean
        get() = p.getBoolean("voiceOn", true)
        set(v) = p.edit().putBoolean("voiceOn", v).apply()
    var bannerOn: Boolean
        get() = p.getBoolean("bannerOn", true)
        set(v) = p.edit().putBoolean("bannerOn", v).apply()
    /** abre o app da oferta (sem aceitar) quando a oferta boa chega por notificação */
    var bringToFront: Boolean
        get() = p.getBoolean("bringToFront", false)
        set(v) = p.edit().putBoolean("bringToFront", v).apply()

    var activeShiftId: Long
        get() = p.getLong("activeShift", -1L)
        set(v) = p.edit().putLong("activeShift", v).apply()
}

enum class Period(val label: String) { TODAY("Hoje"), WEEK("Semana"), MONTH("Mês") }

fun periodRange(period: Period, now: Long = System.currentTimeMillis()): Pair<Long, Long> {
    val c = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    when (period) {
        Period.TODAY -> {}
        Period.WEEK -> { c.firstDayOfWeek = Calendar.MONDAY; c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY); if (c.timeInMillis > now) c.add(Calendar.DAY_OF_MONTH, -7) }
        Period.MONTH -> c.set(Calendar.DAY_OF_MONTH, 1)
    }
    return c.timeInMillis to now + 1
}

data class Summary(
    val gross: Double,
    val trips: Int,
    val km: Double,
    val hours: Double,
    val fuelCost: Double,
    val maintCost: Double,
    val otherExpenses: Double,
    val fuelPaid: Double,
    val byApp: Map<String, Pair<Double, Int>>,
) {
    val net get() = gross - fuelCost - maintCost - otherExpenses
    val netPerKm get() = if (km > 0.5) net / km else null
    val grossPerKm get() = if (km > 0.5) gross / km else null
    val netPerHour get() = if (hours > 0.05) net / hours else null
    val costPerKm get() = if (km > 0.5) (fuelCost + maintCost) / km else null
}

fun summarize(db: Db, s: Settings, from: Long, to: Long, liveKm: Double? = null): Summary {
    val now = System.currentTimeMillis()
    val earnings = db.earningsBetween(from, to)
    val shifts = db.shiftsBetween(from, to)
    val active = s.activeShiftId
    val km = shifts.sumOf { if (it.id == active && liveKm != null) liveKm else it.km }
    val hours = shifts.sumOf { ((it.end ?: now) - it.start).coerceAtLeast(0) } / 3_600_000.0
    val kmpl = s.kmPerLiter.coerceAtLeast(1.0)
    val byApp = earnings.groupBy { it.app }
        .mapValues { (_, l) -> l.sumOf { it.amount } to l.sumOf { it.trips } }
    return Summary(
        gross = earnings.sumOf { it.amount },
        trips = earnings.sumOf { it.trips },
        km = km,
        hours = hours,
        fuelCost = km / kmpl * s.fuelPrice,
        maintCost = km * s.maintPerKm,
        otherExpenses = db.expensesBetween(from, to).sumOf { it.amount },
        fuelPaid = db.fuelBetween(from, to).sumOf { it.amount },
        byApp = byApp,
    )
}

private val brl = NumberFormat.getCurrencyInstance(Locale("pt", "BR"))
fun money(v: Double): String = brl.format(v)
fun num(v: Double, d: Int = 1): String = String.format(Locale("pt", "BR"), "%.${d}f", v)
fun parseNum(s: String): Double? = s.trim().replace("R$", "").replace(" ", "").replace(",", ".").toDoubleOrNull()

fun hoursLabel(h: Double): String {
    val totalMin = (h * 60).toInt()
    return "${totalMin / 60}h${(totalMin % 60).toString().padStart(2, '0')}"
}
