package com.rubens.corrida

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Green = Color(0xFF2ECC71)
val Red = Color(0xFFE74C3C)
val Amber = Color(0xFFF1C40F)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Green, secondary = Amber)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App() }
            }
        }
    }
}

@Composable
fun App() {
    var tab by remember { mutableIntStateOf(0) }
    // força recomposição das telas quando algo é lançado
    var version by remember { mutableIntStateOf(0) }
    val bump: () -> Unit = { version++ }
    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf(
                    Triple("Painel", Icons.Filled.Home, 0),
                    Triple("Turno", Icons.Filled.PlayArrow, 1),
                    Triple("Lançar", Icons.Filled.Add, 2),
                    Triple("Ajustes", Icons.Filled.Settings, 3),
                ).forEach { (label, icon, i) ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Icon(icon, contentDescription = label) }, label = { Text(label) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> DashboardScreen(version)
                1 -> ShiftScreen(version, bump)
                2 -> EntryScreen(version, bump)
                3 -> SettingsScreen(bump)
            }
        }
    }
}

// ------------------------------------------------------------------ Painel

@Composable
fun DashboardScreen(version: Int) {
    val ctx = LocalContext.current
    val db = remember { Db.get(ctx) }
    val settings = remember { Settings(ctx) }
    var period by remember { mutableStateOf(Period.TODAY) }
    val liveKm by TrackingService.km.collectAsState()
    val running by TrackingService.running.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(running) { while (running) { delay(30_000); tick++ } }

    val (from, to) = remember(period, version, tick, liveKm) { periodRange(period) }
    val s = remember(from, to, liveKm) { summarize(db, settings, from, to, if (running) liveKm else null) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Period.entries.forEach { p ->
                FilterChip(selected = period == p, onClick = { period = p }, label = { Text(p.label) })
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Lucro líquido estimado", style = MaterialTheme.typography.labelLarge)
                Text(money(s.net), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = if (s.net >= 0) Green else Red)
                Text("Bruto ${money(s.gross)} · ${s.trips} corridas", style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (period == Period.TODAY) {
            val goal = settings.dailyGoal
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Meta do dia: ${money(goal)} (bruto)", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { (s.gross / goal).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    val falta = goal - s.gross
                    Text(
                        if (falta <= 0) "Meta batida! 🎉" else {
                            "Faltam ${money(falta)}" + (if (s.hours > 0.5 && s.gross > 0) " · ~${hoursLabel(falta / (s.gross / s.hours))} no seu ritmo" else "")
                        }
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val minKm = settings.minPerKm
            Stat("R$/km líquido", s.netPerKm?.let { money(it) } ?: "—", Modifier.weight(1f),
                s.netPerKm?.let { if (it >= minKm) Green else if (it >= minKm * 0.7) Amber else Red })
            Stat("R$/hora líquido", s.netPerHour?.let { money(it) } ?: "—", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Km rodados", num(s.km), Modifier.weight(1f))
            Stat("Tempo online", hoursLabel(s.hours), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Gasolina (est.)", money(s.fuelCost), Modifier.weight(1f))
            Stat("Desgaste moto", money(s.maintCost), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Outras despesas", money(s.otherExpenses), Modifier.weight(1f))
            Stat("Custo por km", s.costPerKm?.let { money(it) } ?: "—", Modifier.weight(1f))
        }

        if (s.byApp.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Por aplicativo", style = MaterialTheme.typography.titleMedium)
                    s.byApp.entries.sortedByDescending { it.value.first }.forEach { (app, v) ->
                        val share = if (s.gross > 0) v.first / s.gross * 100 else 0.0
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(app, fontWeight = FontWeight.SemiBold)
                            Text("${money(v.first)} · ${v.second} corr. · ${num(share, 0)}%")
                        }
                        if (v.second > 0) Text("  média ${money(v.first / v.second)} por corrida", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (s.fuelPaid > 0) {
            Text("Você abasteceu ${money(s.fuelPaid)} neste período.", style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "Gasolina e desgaste são estimados pelos km do GPS e pelos valores em Ajustes.",
            style = MaterialTheme.typography.bodySmall, color = Color.Gray
        )
    }
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color? = null) {
    Card(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = color ?: Color.Unspecified)
        }
    }
}

// ------------------------------------------------------------------ Turno

@Composable
fun ShiftScreen(version: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { Db.get(ctx) }
    val settings = remember { Settings(ctx) }
    val running by TrackingService.running.collectAsState()
    val km by TrackingService.km.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) { while (running) { now = System.currentTimeMillis(); delay(1000) } }

    // retoma o turno se o app foi fechado com turno ativo
    LaunchedEffect(Unit) {
        if (!running && settings.activeShiftId > 0) TrackingService.start(ctx)
    }

    val perms = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    var permError by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.ACCESS_FINE_LOCATION] == true) { permError = false; TrackingService.start(ctx); bump() }
        else permError = true
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (running) {
                    val start = db.shift(settings.activeShiftId)?.start ?: now
                    Text("TURNO RODANDO", color = Green, fontWeight = FontWeight.Bold)
                    Text("${num(km, 2)} km", fontSize = 44.sp, fontWeight = FontWeight.Bold)
                    Text(hoursLabel((now - start) / 3_600_000.0), fontSize = 22.sp)
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { TrackingService.stop(ctx); bump() },
                        colors = ButtonDefaults.buttonColors(containerColor = Red),
                        modifier = Modifier.fillMaxWidth().height(64.dp)
                    ) { Text("ENCERRAR TURNO", fontSize = 18.sp) }
                } else {
                    Text("Fora de turno", color = Color.Gray)
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            if (ok) { TrackingService.start(ctx); bump() } else launcher.launch(perms)
                        },
                        modifier = Modifier.fillMaxWidth().height(64.dp)
                    ) { Text("INICIAR TURNO", fontSize = 18.sp) }
                    if (permError) Text("Preciso da localização precisa pra medir os km.", color = Red)
                }
            }
        }
        Text(
            "Dica: inicie o turno quando ficar online nos apps. O GPS mede os km mesmo com a tela desligada. " +
                "Se o celular matar o app, tire o Corrida Certa da economia de bateria.",
            style = MaterialTheme.typography.bodySmall, color = Color.Gray
        )

        Text("Turnos recentes", style = MaterialTheme.typography.titleMedium)
        val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }
        val shifts = remember(version, running) { db.recentShifts() }
        shifts.forEach { sh ->
            var confirm by remember(sh.id) { mutableStateOf(false) }
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(fmt.format(Date(sh.start)) + (sh.end?.let { " → " + fmt.format(Date(it)) } ?: " → agora"))
                        Text("${num(sh.km, 1)} km · ${hoursLabel(((sh.end ?: now) - sh.start) / 3_600_000.0)}", color = Color.Gray)
                    }
                    if (sh.end != null) TextButton(onClick = {
                        if (confirm) { db.deleteShift(sh.id); bump() } else confirm = true
                    }) { Text(if (confirm) "Confirmar" else "Apagar", color = Red) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Lançamentos

@Composable
fun EntryScreen(version: Int, bump: () -> Unit) {
    var kind by remember { mutableIntStateOf(0) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Ganho", "Abastecer", "Despesa").forEachIndexed { i, l ->
                FilterChip(selected = kind == i, onClick = { kind = i }, label = { Text(l) })
            }
        }
        when (kind) {
            0 -> EarningForm(bump)
            1 -> FuelForm(bump)
            2 -> ExpenseForm(bump)
        }
        HorizontalDivider()
        RecentEntries(version, bump)
    }
}

@Composable
fun NumField(label: String, value: String, onChange: (String) -> Unit, decimal: Boolean = true) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun EarningForm(bump: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { Db.get(ctx) }
    var app by remember { mutableStateOf(APPS.first()) }
    var amount by remember { mutableStateOf("") }
    var trips by remember { mutableStateOf("1") }
    var msg by remember { mutableStateOf("") }
    Text("App", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        APPS.forEach { a -> FilterChip(selected = app == a, onClick = { app = a }, label = { Text(a) }) }
    }
    NumField("Valor recebido (R$)", amount, { amount = it })
    NumField("Nº de corridas/entregas", trips, { trips = it }, decimal = false)
    Text("Pode lançar corrida por corrida, ou o total do dia de cada app.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    Button(onClick = {
        val v = parseNum(amount)
        if (v == null || v <= 0) { msg = "Valor inválido"; return@Button }
        db.addEarning(System.currentTimeMillis(), app, v, trips.toIntOrNull()?.coerceAtLeast(0) ?: 1, "")
        amount = ""; trips = "1"; msg = "✔ ${money(v)} no $app"; bump()
    }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Salvar ganho") }
    if (msg.isNotEmpty()) Text(msg)
}

@Composable
fun FuelForm(bump: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { Db.get(ctx) }
    val settings = remember { Settings(ctx) }
    var amount by remember { mutableStateOf("") }
    var price by remember { mutableStateOf(num(settings.fuelPrice, 2)) }
    var msg by remember { mutableStateOf("") }
    NumField("Valor pago (R$)", amount, { amount = it })
    NumField("Preço do litro (R$)", price, { price = it })
    val liters = parseNum(amount)?.let { a -> parseNum(price)?.takeIf { it > 0 }?.let { a / it } }
    if (liters != null) Text("≈ ${num(liters, 2)} litros")
    Text("Pra medir seu consumo real, abasteça sempre completando o tanque.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    Button(onClick = {
        val a = parseNum(amount); val p = parseNum(price)
        if (a == null || p == null || a <= 0 || p <= 0) { msg = "Preencha valor e preço"; return@Button }
        db.addFuel(System.currentTimeMillis(), a / p, a)
        settings.fuelPrice = p
        amount = ""; msg = "✔ Abastecimento salvo"; bump()
    }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Salvar abastecimento") }
    if (msg.isNotEmpty()) Text(msg)
    db.realKmPerLiter()?.let { real ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Seu consumo real: ${num(real)} km/l", fontWeight = FontWeight.Bold)
                Text("Nos ajustes está ${num(settings.kmPerLiter)} km/l.", color = Color.Gray)
                TextButton(onClick = { settings.kmPerLiter = real; msg = "✔ Consumo atualizado"; bump() }) { Text("Usar consumo real") }
            }
        }
    }
}

@Composable
fun ExpenseForm(bump: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { Db.get(ctx) }
    var cat by remember { mutableStateOf(EXPENSE_CATEGORIES.first()) }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    Text("Categoria", style = MaterialTheme.typography.labelLarge)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        EXPENSE_CATEGORIES.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { c -> FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) }) }
            }
        }
    }
    NumField("Valor (R$)", amount, { amount = it })
    OutlinedTextField(note, { note = it }, label = { Text("Observação (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Text(
        "Óleo, pneu e revisão já entram no \"desgaste por km\" dos Ajustes. Lance aqui só o que você quiser ver separado.",
        style = MaterialTheme.typography.bodySmall, color = Color.Gray
    )
    Button(onClick = {
        val v = parseNum(amount)
        if (v == null || v <= 0) { msg = "Valor inválido"; return@Button }
        db.addExpense(System.currentTimeMillis(), cat, v, note.trim())
        amount = ""; note = ""; msg = "✔ Despesa salva"; bump()
    }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Salvar despesa") }
    if (msg.isNotEmpty()) Text(msg)
}

private data class Row3(val table: String, val id: Long, val ts: Long, val title: String, val value: String)

@Composable
fun RecentEntries(version: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { Db.get(ctx) }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }
    val (from, to) = periodRange(Period.MONTH)
    val rows = remember(version) {
        (db.earningsBetween(from, to).map { Row3("earnings", it.id, it.ts, "${it.app} · ${it.trips} corr.", "+" + money(it.amount)) } +
            db.fuelBetween(from, to).map { Row3("fuel", it.id, it.ts, "Gasolina · ${num(it.liters, 1)} L", "-" + money(it.amount)) } +
            db.expensesBetween(from, to).map { Row3("expenses", it.id, it.ts, it.category + if (it.note.isNotEmpty()) " · ${it.note}" else "", "-" + money(it.amount)) })
            .sortedByDescending { it.ts }.take(40)
    }
    Text("Lançamentos do mês", style = MaterialTheme.typography.titleMedium)
    if (rows.isEmpty()) Text("Nada lançado ainda.", color = Color.Gray)
    rows.forEach { r ->
        var confirm by remember(r.table, r.id) { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.title)
                Text(fmt.format(Date(r.ts)), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            Text(r.value, color = if (r.value.startsWith("+")) Green else Red, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { if (confirm) { db.delete(r.table, r.id); bump() } else confirm = true }) {
                Text(if (confirm) "Ok?" else "✕", color = Color.Gray)
            }
        }
    }
}

// ------------------------------------------------------------------ Ajustes

@Composable
fun SettingsScreen(bump: () -> Unit) {
    val ctx = LocalContext.current
    val s = remember { Settings(ctx) }
    val db = remember { Db.get(ctx) }
    var kmpl by remember { mutableStateOf(num(s.kmPerLiter)) }
    var price by remember { mutableStateOf(num(s.fuelPrice, 2)) }
    var maint by remember { mutableStateOf(num(s.maintPerKm, 2)) }
    var goal by remember { mutableStateOf(num(s.dailyGoal, 0)) }
    var minKm by remember { mutableStateOf(num(s.minPerKm, 2)) }
    var msg by remember { mutableStateOf("") }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Sua moto", style = MaterialTheme.typography.titleMedium)
        NumField("Consumo (km por litro)", kmpl, { kmpl = it })
        NumField("Preço da gasolina (R$/L)", price, { price = it })
        NumField("Desgaste por km (R$) — óleo, pneu, relação, revisão", maint, { maint = it })
        Text(
            "Ex.: se você gasta ~R$ 1.200 a cada 10.000 km com manutenção, coloque 0,12.",
            style = MaterialTheme.typography.bodySmall, color = Color.Gray
        )
        Text("Metas", style = MaterialTheme.typography.titleMedium)
        NumField("Meta diária bruta (R$)", goal, { goal = it })
        NumField("Mínimo aceitável (R$ líquido por km)", minKm, { minKm = it })
        Button(onClick = {
            parseNum(kmpl)?.takeIf { it > 0 }?.let { s.kmPerLiter = it }
            parseNum(price)?.takeIf { it > 0 }?.let { s.fuelPrice = it }
            parseNum(maint)?.takeIf { it >= 0 }?.let { s.maintPerKm = it }
            parseNum(goal)?.takeIf { it > 0 }?.let { s.dailyGoal = it }
            parseNum(minKm)?.takeIf { it > 0 }?.let { s.minPerKm = it }
            msg = "✔ Salvo"; bump()
        }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Salvar") }
        if (msg.isNotEmpty()) Text(msg)

        HorizontalDivider()
        OfferReaderSettings()

        HorizontalDivider()
        Text("Exportar", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { shareCsv(ctx, db) }, modifier = Modifier.fillMaxWidth()) { Text("Compartilhar tudo em CSV (planilha)") }
        Text("Seus dados ficam só neste celular. Exporte de vez em quando como backup.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    }
}

fun shareCsv(ctx: android.content.Context, db: Db) {
    val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    val all = 0L to Long.MAX_VALUE
    val sb = StringBuilder("tipo;data;app_categoria;valor;km;litros;corridas;obs\n")
    db.shiftsBetween(all.first, all.second).forEach {
        sb.append("turno;${f.format(Date(it.start))};;;${"%.2f".format(Locale.US, it.km)};;;${it.end?.let { e -> "fim " + f.format(Date(e)) } ?: "em andamento"}\n")
    }
    db.earningsBetween(all.first, all.second).forEach { sb.append("ganho;${f.format(Date(it.ts))};${it.app};${"%.2f".format(Locale.US, it.amount)};;;${it.trips};${it.note}\n") }
    db.fuelBetween(all.first, all.second).forEach { sb.append("combustivel;${f.format(Date(it.ts))};;${"%.2f".format(Locale.US, it.amount)};;${"%.2f".format(Locale.US, it.liters)};;\n") }
    db.expensesBetween(all.first, all.second).forEach { sb.append("despesa;${f.format(Date(it.ts))};${it.category};${"%.2f".format(Locale.US, it.amount)};;;;${it.note}\n") }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Corrida Certa - dados")
        putExtra(Intent.EXTRA_TEXT, sb.toString())
    }
    ctx.startActivity(Intent.createChooser(send, "Exportar dados"))
}

// ------------------------------------------------------------------ Leitor de ofertas

fun isAccessibilityOn(ctx: android.content.Context): Boolean {
    val enabled = android.provider.Settings.Secure.getString(
        ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.contains(ctx.packageName + "/", ignoreCase = true) && enabled.contains("OfferReaderService")
}

fun isNotifAccessOn(ctx: android.content.Context): Boolean =
    androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

@Composable
fun OfferReaderSettings() {
    val ctx = LocalContext.current
    val s = remember { Settings(ctx) }
    val db = remember { Db.get(ctx) }
    var refresh by remember { mutableIntStateOf(0) }
    // reavalia o status ao voltar das telas de configuração do Android
    LaunchedEffect(Unit) { while (true) { delay(2000); refresh++ } }
    val acc = remember(refresh) { isAccessibilityOn(ctx) }
    val notif = remember(refresh) { isNotifAccessOn(ctx) }
    var voice by remember { mutableStateOf(s.voiceOn) }
    var banner by remember { mutableStateOf(s.bannerOn) }
    var front by remember { mutableStateOf(s.bringToFront) }
    var showLog by remember { mutableStateOf(false) }

    Text("Leitor de ofertas (beta)", style = MaterialTheme.typography.titleMedium)
    Text(
        "Lê as ofertas do iFood, Keeta, Uber e 99, calcula o R$/km líquido e fala no fone. Nunca aceita nada sozinho.",
        style = MaterialTheme.typography.bodySmall, color = Color.Gray
    )
    PermRow("Leitura de tela (acessibilidade)", acc) {
        ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
    PermRow("Leitura de notificações", notif) {
        ctx.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
    if (!acc) Text(
        "Em Acessibilidade, procure \"Corrida Certa - leitor de ofertas\" (às vezes fica em \"Apps instalados\"). " +
            "Se aparecer \"configuração restrita\", vá em Apps → Corrida Certa → ⋮ → Permitir configurações restritas.",
        style = MaterialTheme.typography.bodySmall, color = Amber
    )
    SwitchRow("Falar a oferta no fone", voice) { voice = it; s.voiceOn = it }
    SwitchRow("Balão colorido por cima da tela", banner) { banner = it; s.bannerOn = it }
    SwitchRow("Abrir o app quando a oferta for boa (sem aceitar)", front) { front = it; s.bringToFront = it }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            Voice.init(ctx)
            val r = handleOfferText(ctx, "Uber", "teste", "Teste | R$ 14,50 | 1,2 km até a coleta | Viagem 6,3 km | 18 min | Aceitar")
            if (r == null) Voice.speak("Teste repetido, espere alguns segundos.")
            refresh++
        }) { Text("Testar voz") }
        OutlinedButton(onClick = { showLog = !showLog }) { Text(if (showLog) "Esconder capturas" else "Ver capturas") }
    }
    if (showLog) {
        val caps = remember(refresh) { db.recentCaptures(20) }
        val fmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale("pt", "BR")) }
        if (caps.isEmpty()) Text("Nenhuma oferta capturada ainda.", color = Color.Gray)
        caps.forEach { c ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text(c.summary, fontWeight = FontWeight.SemiBold)
                    Text("${fmt.format(Date(c.ts))} · ${c.source}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    Text(c.raw.take(300), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            }
        }
        Text(
            "Se alguma oferta for lida errado, exporte e me mande essas capturas pra eu ajustar a leitura de cada app.",
            style = MaterialTheme.typography.bodySmall, color = Color.Gray
        )
    }
}

@Composable
fun PermRow(label: String, on: Boolean, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text((if (on) "✅ " else "⚠️ ") + label, Modifier.weight(1f))
        if (!on) TextButton(onClick = open) { Text("Ativar") }
    }
}

@Composable
fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}
