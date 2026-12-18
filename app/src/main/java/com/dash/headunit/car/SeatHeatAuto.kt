package com.dash.headunit.car

import android.content.Context
import android.util.Log
import com.dash.headunit.settings.AppSettings

/**
 * Автопрогрев при запуске двигателя: одноразовая проверка температуры.
 *
 * Вызывается один раз при переходе «двигатель завёлся» (engineOn false→true):
 * - читает забортную температуру (Desay яч. 16,19);
 * - если ниже порога из настроек → включает подогрев сидений и лобовое стекло;
 * - если не ниже → ничего не делает.
 *
 * Порог: «Порог прогрева» в настройках приложения (°C, по умолчанию 0).
 */
object SeatHeatAuto {

    private const val TAG = "SeatHeatAuto"

    /**
     * Проверить и включить подогревы, если холоднее порога. Все чтения/записи
     * шины — на вызывающем потоке (IO), как у tickShadeTick.
     */
    fun onEngineStarted(context: Context) {
        if (!AppSettings.autoHeatEnabled(context)) return

        // Свежий снимок CarHub уже содержит outsideTempC (ячейка 16,19).
        val temp = CarHub.freshData()?.outsideTempC
        if (temp == null) {
            Log.w(TAG, "outside temp not available, skip")
            return
        }
        val threshold = AppSettings.autoHeatThreshold(context) / 10f
        if (temp >= threshold) {
            Log.i(TAG, "warm ($temp °C ≥ $threshold °C), no action")
            return
        }

        Log.i(TAG, "cold ($temp °C < $threshold °C) → turning on heaters")
        applyHeaters(context)
    }

    /** Включить подогревы через штатный ClimateControl.send (та же шина Desay SV ICarInfo). */
    private fun applyHeaters(context: Context) {
        val level = AppSettings.seatHeatLevels(context)
        try {
            // Сиденья — абсолютный уровень (absolute=true в Cmd); значение
            // не ниже уже выставленного вручную автологика не снижает.
            ClimateControl.send(context, ClimateControl.Cmd.SEAT_DRIVER, level)
            ClimateControl.send(context, ClimateControl.Cmd.SEAT_PASS, level)
            ClimateLog.write(context, "Автопрогрев: сиденья → $level ступ.")

            // Лобовое: запись toggle (яч. 16,53) — пишем только из выключенного,
            // иначе повторная запись turned бы его обратно.
            val glassOff = readGlassOff(context)
            if (glassOff) {
                ClimateControl.send(context, ClimateControl.Cmd.WINDSHIELD_HEAT, 1)
                ClimateLog.write(context, "Автопрогрев: лобовое → вкл")
            }
        } catch (e: Exception) {
            Log.e(TAG, "applyHeaters failed", e)
        }
    }

    /** Обогрев стекла сейчас выключен? Читаем напрямую с шины (16,65). */
    private fun readGlassOff(context: Context): Boolean {
        val raw = DesayCarReader(context).readInt(16, 65) ?: return true
        return raw != 1
    }
}