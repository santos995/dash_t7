package com.dash.headunit.car

import android.content.Context
import android.util.Log
import com.dash.headunit.settings.AppSettings

/**
 * «Автопрогрев по забортной температуре»: при заданной вручную температуре
 * за бортом включает подогрев сидений и обогрев лобового, когда на улице
 * холодно, и выключает, когда потеплело. Аналог голосовой команды Jarvis
 * («Джарвис, включи подогрев сиденья»), но без покупки полного ассистента:
 * решение принимает [SeatHeatLogic] (чистый автомат), запись — существующий
 * [ClimateControl.send] с проверкой ячейки чтения, состояние читается из
 * [ClimateHub]. Вызывается из цикла опроса [CarHub]; не с главного потока.
 */
object SeatHeatAuto {

    private const val TAG = "SeatHeatAuto"

    private val state = SeatHeatLogic.State()

    /** Тик: прочитать состояние и применить решения [SeatHeatLogic]. */
    fun tick(context: Context) {
        try {
            if (!AppSettings.autoHeatEnabled(context)) return
            val data = CarHub.freshData() ?: return
            val climate = ClimateHub.data
            val step = SeatHeatLogic.step(
                state,
                SeatHeatLogic.Input(
                    engineOn = TripTracker.engineOn(data),
                    tempC = data.outsideTempC,
                    seats = listOf(climate?.seatHeatDriver, climate?.seatHeatPass),
                    glassOn = climate?.windshieldHeat,
                    seatTh = thOrNull(AppSettings.autoHeatSeatThreshold(context)),
                    glassTh = thOrNull(AppSettings.autoHeatGlassThreshold(context))
                )
            )
            var wrote = false
            if (step.writeSeatsOn) { applySeatsOn(context, step.seatLevel); wrote = true }
            if (step.writeSeatsOff) { applySeatsOff(context); wrote = true }
            if (step.writeGlassOn) { applyGlassOn(context); wrote = true }
            if (step.writeGlassOff) { applyGlassOff(context); wrote = true }
            if (wrote) state.suppress()
        } catch (e: Exception) {
            Log.w(TAG, "tick", e)
        }
    }

    /** Включить подогрев передних сидений на уровень 1..[SeatHeatLogic.DEFAULT_LEVELS]. */
    private fun applySeatsOn(context: Context, level: Int) {
        if (level < 1) return
        ClimateLog.write(context, "Автопрогрев: сиденья → уровень $level")
        ClimateControl.send(context, ClimateControl.Cmd.SEAT_DRIVER, level)
        ClimateControl.send(context, ClimateControl.Cmd.SEAT_PASS, level)
    }

    /** Выключить подогрев передних сидений (0 — «выкл», см. sendOff в [ClimateControl]). */
    private fun applySeatsOff(context: Context) {
        ClimateLog.write(context, "Автопрогрев: сиденья → выкл")
        ClimateControl.send(context, ClimateControl.Cmd.SEAT_DRIVER, 0)
        ClimateControl.send(context, ClimateControl.Cmd.SEAT_PASS, 0)
    }

    /** Включить обогрев лобового. */
    private fun applyGlassOn(context: Context) {
        ClimateLog.write(context, "Автопрогрев: обогрев лобового → вкл")
        ClimateControl.send(context, ClimateControl.Cmd.WINDSHIELD_HEAT, 1)
    }

    /** Выключить обогрев лобового. */
    private fun applyGlassOff(context: Context) {
        ClimateLog.write(context, "Автопрогрев: обогрев лобового → выкл")
        ClimateControl.send(context, ClimateControl.Cmd.WINDSHIELD_HEAT, 0)
    }

    /** Настройка 0 = «не задан»; иначе °C × 10. */
    private fun thOrNull(deci: Int): Float? =
        if (deci == 0) null else deci / 10f

    /** Для тестов: сбросить память автомата. */
    internal fun resetForTests() = state.reset()
}