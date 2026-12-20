package com.example.voltpulse

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** JNI bridge to native-lib.cpp. */
object Native {
    init {
        System.loadLibrary("voltpulse")
    }

    external fun readSample(): DoubleArray
}

data class Metrics(
    val currentMa: Double,
    val voltageMv: Double,
    val batteryC: Double,
    val cpuC: Double,
    val memTotalMb: Double,
    val memAvailMb: Double
) {
    /** Power in watts = |current| * voltage. */
    val powerW: Double
        get() = if (currentMa.isNaN() || voltageMv.isNaN()) Double.NaN
        else abs(currentMa) * voltageMv / 1_000_000.0
}

private fun pick(native: Double, fallback: Double): Double =
    if (native.isNaN()) fallback else native

/** Reads sysfs/proc through native code; falls back to Android APIs when access is blocked. */
fun readMetrics(ctx: Context): Metrics {
    val native = try {
        Native.readSample()
    } catch (e: Throwable) {
        DoubleArray(6) { Double.NaN }
    }

    val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    val sticky = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    val apiCurrentUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    val apiMa = if (apiCurrentUa == Int.MIN_VALUE) Double.NaN else apiCurrentUa / 1000.0

    val rawV = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
    val apiMv = if (rawV > 0) rawV.toDouble() else Double.NaN

    val rawT = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
    val apiTempC = if (sticky != null && rawT != 0) rawT / 10.0 else Double.NaN

    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val mi = ActivityManager.MemoryInfo()
    am.getMemoryInfo(mi)
    val apiTotalMb = mi.totalMem / 1048576.0
    val apiAvailMb = mi.availMem / 1048576.0

    return Metrics(
        currentMa = pick(native.getOrElse(0) { Double.NaN }, apiMa),
        voltageMv = pick(native.getOrElse(1) { Double.NaN }, apiMv),
        batteryC = pick(native.getOrElse(2) { Double.NaN }, apiTempC),
        cpuC = native.getOrElse(3) { Double.NaN },
        memTotalMb = pick(native.getOrElse(4) { Double.NaN }, apiTotalMb),
        memAvailMb = pick(native.getOrElse(5) { Double.NaN }, apiAvailMb)
    )
}

private fun fmt(v: Double, unit: String, digits: Int = 0): String =
    if (v.isNaN()) "—" else "%.${digits}f %s".format(v, unit)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    VoltPulseScreen()
                }
            }
        }
    }
}

@Composable
fun VoltPulseScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var m by remember { mutableStateOf(readMetrics(ctx)) }
    var testing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            m = readMetrics(ctx)
            delay(1000)
        }
    }

    fun startTest() {
        scope.launch {
            testing = true
            result = null
            progress = 0
            val samples = mutableListOf<Double>()
            for (i in 1..15) {
                delay(1000)
                progress = i
                val p = readMetrics(ctx).powerW
                if (!p.isNaN()) samples += p
            }
            testing = false
            result = if (samples.isEmpty()) "Нет данных о мощности" else "Средняя %.2f Вт (мин %.2f, макс %.2f)".format(samples.average(), samples.min(), samples.max())
        }
    }

    val usedMb = m.memTotalMb - m.memAvailMb
    val memText = if (m.memTotalMb.isNaN() || m.memAvailMb.isNaN()) "—"
    else "%.0f / %.0f МБ".format(usedMb, m.memTotalMb)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("VoltPulse", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(fmt(m.powerW, "Вт", 2), fontSize = 52.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))

        MetricCard("Ток", fmt(m.currentMa, "мА"))
        MetricCard("Напряжение", fmt(m.voltageMv, "мВ"))
        MetricCard("Температура батареи", fmt(m.batteryC, "°C", 1))
        MetricCard("Температура CPU", fmt(m.cpuC, "°C", 1))
        MetricCard("Память (исп. / всего)", memText)

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { startTest() },
            enabled = !testing,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (testing) "Тест: $progress / 15 с" else "Тест зарядки 15 с")
        }
        result?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun MetricCard(title: String, value: String) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(value, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
