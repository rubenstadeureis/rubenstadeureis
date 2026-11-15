package com.rubens.corrida

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

val APPS = listOf("iFood", "Keeta", "Uber", "99", "Outro")
val EXPENSE_CATEGORIES = listOf("Manutenção", "Óleo", "Pneu", "Alimentação", "Celular/Internet", "Outro")

data class Shift(val id: Long, val start: Long, val end: Long?, val km: Double)
data class Earning(val id: Long, val ts: Long, val app: String, val amount: Double, val trips: Int, val note: String)
data class Fuel(val id: Long, val ts: Long, val liters: Double, val amount: Double)
data class Expense(val id: Long, val ts: Long, val category: String, val amount: Double, val note: String)

class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "corrida.db", null, 2) {

    companion object {
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(ctx.applicationContext).also { inst = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE shifts(id INTEGER PRIMARY KEY AUTOINCREMENT, start_ms INTEGER NOT NULL, end_ms INTEGER, km REAL NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE earnings(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, app TEXT NOT NULL, amount REAL NOT NULL, trips INTEGER NOT NULL DEFAULT 1, note TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE fuel(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, liters REAL NOT NULL, amount REAL NOT NULL)")
        db.execSQL("CREATE TABLE expenses(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, category TEXT NOT NULL, amount REAL NOT NULL, note TEXT NOT NULL DEFAULT '')")
        createCaptures(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createCaptures(db)
    }

    private fun createCaptures(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS captures(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, app TEXT NOT NULL, source TEXT NOT NULL, raw TEXT NOT NULL, summary TEXT NOT NULL)")
    }

    // ---------- capturas do leitor de ofertas (diagnóstico) ----------
    fun addCapture(ts: Long, app: String, source: String, raw: String, summary: String) {
        writableDatabase.insert("captures", null, ContentValues().apply {
            put("ts", ts); put("app", app); put("source", source); put("raw", raw.take(2000)); put("summary", summary)
        })
        writableDatabase.execSQL("DELETE FROM captures WHERE id NOT IN (SELECT id FROM captures ORDER BY id DESC LIMIT 300)")
    }

    data class Capture(val ts: Long, val app: String, val source: String, val raw: String, val summary: String)

    fun recentCaptures(limit: Int = 30): List<Capture> {
        val out = mutableListOf<Capture>()
        readableDatabase.rawQuery("SELECT ts, app, source, raw, summary FROM captures ORDER BY id DESC LIMIT $limit", null).use { c ->
            while (c.moveToNext()) out += Capture(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4))
        }
        return out
    }

    // ---------- turnos ----------
    fun startShift(now: Long): Long =
        writableDatabase.insert("shifts", null, ContentValues().apply { put("start_ms", now); put("km", 0.0) })

    fun updateShiftKm(id: Long, km: Double) {
        writableDatabase.update("shifts", ContentValues().apply { put("km", km) }, "id=?", arrayOf(id.toString()))
    }

    fun endShift(id: Long, now: Long) {
        writableDatabase.update("shifts", ContentValues().apply { put("end_ms", now) }, "id=?", arrayOf(id.toString()))
    }

    fun shift(id: Long): Shift? = shifts("id=?", arrayOf(id.toString())).firstOrNull()

    fun shiftsBetween(from: Long, to: Long) = shifts("start_ms>=? AND start_ms<?", arrayOf(from.toString(), to.toString()))

    fun recentShifts(limit: Int = 30) = shifts(null, null, limit)

    fun deleteShift(id: Long) = writableDatabase.delete("shifts", "id=?", arrayOf(id.toString()))

    private fun shifts(where: String?, args: Array<String>?, limit: Int? = null): List<Shift> {
        val out = mutableListOf<Shift>()
        readableDatabase.query("shifts", null, where, args, null, null, "start_ms DESC", limit?.toString()).use { c ->
            while (c.moveToNext()) {
                val endIdx = c.getColumnIndexOrThrow("end_ms")
                out += Shift(
                    c.getLong(c.getColumnIndexOrThrow("id")),
                    c.getLong(c.getColumnIndexOrThrow("start_ms")),
                    if (c.isNull(endIdx)) null else c.getLong(endIdx),
                    c.getDouble(c.getColumnIndexOrThrow("km")),
                )
            }
        }
        return out
    }

    // ---------- ganhos ----------
    fun addEarning(ts: Long, app: String, amount: Double, trips: Int, note: String) {
        writableDatabase.insert("earnings", null, ContentValues().apply {
            put("ts", ts); put("app", app); put("amount", amount); put("trips", trips); put("note", note)
        })
    }

    fun earningsBetween(from: Long, to: Long): List<Earning> {
        val out = mutableListOf<Earning>()
        readableDatabase.query("earnings", null, "ts>=? AND ts<?", arrayOf(from.toString(), to.toString()), null, null, "ts DESC").use { c ->
            while (c.moveToNext()) out += Earning(
                c.getLong(0), c.getLong(1), c.getString(2), c.getDouble(3), c.getInt(4), c.getString(5)
            )
        }
        return out
    }

    // ---------- combustível ----------
    fun addFuel(ts: Long, liters: Double, amount: Double) {
        writableDatabase.insert("fuel", null, ContentValues().apply { put("ts", ts); put("liters", liters); put("amount", amount) })
    }

    fun fuelBetween(from: Long, to: Long): List<Fuel> {
        val out = mutableListOf<Fuel>()
        readableDatabase.query("fuel", null, "ts>=? AND ts<?", arrayOf(from.toString(), to.toString()), null, null, "ts DESC").use { c ->
            while (c.moveToNext()) out += Fuel(c.getLong(0), c.getLong(1), c.getDouble(2), c.getDouble(3))
        }
        return out
    }

    // ---------- despesas ----------
    fun addExpense(ts: Long, category: String, amount: Double, note: String) {
        writableDatabase.insert("expenses", null, ContentValues().apply {
            put("ts", ts); put("category", category); put("amount", amount); put("note", note)
        })
    }

    fun expensesBetween(from: Long, to: Long): List<Expense> {
        val out = mutableListOf<Expense>()
        readableDatabase.query("expenses", null, "ts>=? AND ts<?", arrayOf(from.toString(), to.toString()), null, null, "ts DESC").use { c ->
            while (c.moveToNext()) out += Expense(c.getLong(0), c.getLong(1), c.getString(2), c.getDouble(3), c.getString(4))
        }
        return out
    }

    fun delete(table: String, id: Long) = writableDatabase.delete(table, "id=?", arrayOf(id.toString()))

    /**
     * Consumo real (km/l) pelo método "tanque a tanque": km rodados pelo GPS desde o primeiro
     * abastecimento, divididos pelos litros de todos os abastecimentos menos o último
     * (o combustível do último ainda está no tanque). Null se houver dados insuficientes.
     */
    fun realKmPerLiter(): Double? {
        val fuels = fuelBetween(0, Long.MAX_VALUE).sortedBy { it.ts }
        if (fuels.size < 2) return null
        val litersUsed = fuels.dropLast(1).sumOf { it.liters }
        val km = shiftsBetween(fuels.first().ts, fuels.last().ts).sumOf { it.km }
        if (litersUsed <= 0 || km < 20) return null
        return km / litersUsed
    }
}
