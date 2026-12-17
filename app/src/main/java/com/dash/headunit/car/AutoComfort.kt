package com.dash.headunit.car

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.dash.headunit.settings.AppSettings
import kotlinx.coroutines.*

/** Записывает показания до 10 минут, даже когда дашборд скрыт. Команды автомобилю не отправляет. */
object AutoComfort {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var capture: Job? = null
    private var reader: DesayCarReader? = null

    fun settings(context: Context) = context.getSharedPreferences("auto_comfort", Context.MODE_PRIVATE)

    // Главный экран и служба уведомлений вызывают этот метод в главном потоке.
    fun start(context: Context, source: String, restart: Boolean = false) {
        val app = context.applicationContext
        val prefs = settings(app)
        if (restart || !prefs.getBoolean("monitor", false)) {
            capture?.cancel()
            capture = null
        }
        if (!prefs.getBoolean("monitor", false) || capture?.isActive == true) return
        val car = reader ?: DesayCarReader(app).also { reader = it }
        val threshold = prefs.getInt("threshold", 5)
        val seconds = prefs.getInt("delay", 20)
        val levels = AppSettings.seatHeatLevels(app)
        capture = scope.launch {
            fun record(line: String) {
                Log.i("AutoComfort", line)
                ClimateLog.write(app, "AutoComfort $line")
            }
            val policy = ComfortPolicy()
            val begin = SystemClock.elapsedRealtime()
            var last = ""
            record("start=$source threshold=$threshold delay=$seconds remote=unknown read-only")
            while (isActive && SystemClock.elapsedRealtime() - begin < 600_000L) {
                try {
                    val engine = car.readInt(0, 27)
                    val seat = car.readInt(0, 95)
                    val door = car.readInt(4, 15)
                    val temp = CarScaling.outsideTemp(car.readInt(16, 19))
                    val result = policy.preview(SystemClock.elapsedRealtime(), engine, seat, temp,
                        threshold, seconds, levels)
                    val line = "engine=$engine door=$door seat=$seat outside=$temp remote=unknown $result"
                    if (line != last) record(line)
                    last = line
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    record("read failed: ${e.javaClass.simpleName}")
                    break
                }
                delay(2000L)
            }
            record("end")
        }
    }
}
