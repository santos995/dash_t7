package com.dash.headunit.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Математика «автопрогрева по забортной температуре» ([SeatHeatLogic]) на синтетике. */
class SeatHeatAutoTest {

    private fun input(
        tempC: Float?,
        seats: List<Int?> = listOf(0, 0),
        glassOn: Boolean? = false,
        engineOn: Boolean = true,
        seatTh: Float? = 5f,
        glassTh: Float? = 8f
    ) = SeatHeatLogic.Input(engineOn, tempC, seats, glassOn, seatTh, glassTh)

    @Test
    fun engineOff_orNoTemp_doesNothingAndResets() {
        val st = SeatHeatLogic.State()
        val s = SeatHeatLogic.step(st, input(tempC = -10f, engineOn = false))
        assertFalse(s.writeSeatsOn || s.writeGlassOn)
        assertEquals(SeatHeatLogic.Step(), s)
        repeat(3) { SeatHeatLogic.step(st, input(tempC = -12f)) } // накопить счётчики…
        SeatHeatLogic.step(st, input(tempC = null)) // …и сбросить
        val after = SeatHeatLogic.step(st, input(tempC = -12f))
        assertFalse(after.writeSeatsOn) // отсчёт заново с нуля
        assertEquals(1, st.onWaitSeats)
    }

    @Test
    fun coldForFullDelay_turnsBothOn() {
        val st = SeatHeatLogic.State()
        var onTick = -1
        repeat(SeatHeatLogic.ON_TICKS + 2) { i ->
            val s = SeatHeatLogic.step(st, input(tempC = -12f))
            if (s.writeSeatsOn || s.writeGlassOn) onTick = i
        }
        // Включение наступает ровно на ON_TICKS-м тике (0-based индекс ON_TICKS-1).
        assertEquals(SeatHeatLogic.ON_TICKS - 1, onTick)
    }

    @Test
    fun interruptedCounter_resetsWait() {
        val st = SeatHeatLogic.State()
        repeat(4) { SeatHeatLogic.step(st, input(tempC = -12f)) }
        SeatHeatLogic.step(st, input(tempC = 6f)) // тепло вне полосы — сброс
        var fired = false
        repeat(SeatHeatLogic.ON_TICKS) {
            if (SeatHeatLogic.step(st, input(tempC = -12f)).writeSeatsOn) fired = true
        }
        assertTrue(fired) // отсчёт прошёл целиком со второго захода
    }

    @Test
    fun hysteresisBand_doesNotTurnOff() {
        val st = SeatHeatLogic.State()
        SeatHeatLogic.step(st, input(tempC = -12f, seats = listOf(2, 2), glassOn = true))
        // Тёплее порога сидений, но в полосе запаса (5 < t <= 7) — не выключаем.
        repeat(SeatHeatLogic.OFF_TICKS + 5) {
            val s = SeatHeatLogic.step(st, input(tempC = 6.5f, seats = listOf(2, 2), glassOn = true))
            assertFalse("выкл в гистерезисе", s.writeSeatsOff)
        }
    }

    @Test
    fun warmLongEnough_turnsEverythingOff() {
        val st = SeatHeatLogic.State()
        SeatHeatLogic.step(st, input(tempC = -12f, seats = listOf(2, 2), glassOn = true))
        var seatsOff = false
        var glassOff = false
        // Как в бою: после записи состояние не меняется сразу — тик с тем же
        // входом ничего не решает (suppress), затем решение повторяется.
        repeat(SeatHeatLogic.OFF_TICKS + SeatHeatLogic.SUPPRESS_TICKS + 4) {
            val s = SeatHeatLogic.step(st, input(tempC = 12f, seats = listOf(2, 2), glassOn = true))
            if (s.writeSeatsOff) { seatsOff = true; st.suppress() }
            if (s.writeGlassOff) { glassOff = true; st.suppress() }
        }
        assertTrue(seatsOff)
        assertTrue(glassOff)
    }

    @Test
    fun afterWrite_suppressWindowBlocksRepeatWrite() {
        val st = SeatHeatLogic.State()
        SeatHeatLogic.step(st, input(tempC = -12f, seats = listOf(2, 2), glassOn = true))
        // Тик решения: запись happened (эмулируем через suppress).
        st.suppress()
        repeat(SeatHeatLogic.SUPPRESS_TICKS) {
            val s = SeatHeatLogic.step(st, input(tempC = 12f, seats = listOf(2, 2), glassOn = true))
            assertFalse("повторная запись в окне suppress", s.writeSeatsOff || s.writeGlassOff)
        }
        // После окна решение может повториться.
        var fired = false
        repeat(SeatHeatLogic.OFF_TICKS + 2) {
            val s = SeatHeatLogic.step(st, input(tempC = 12f, seats = listOf(2, 2), glassOn = true))
            if (s.writeSeatsOff || s.writeGlassOff) fired = true
        }
        assertTrue(fired)
    }

    @Test
    fun levelFromCurrent_maxClamped() {
        val st = SeatHeatLogic.State()
        var lvl = 0
        repeat(SeatHeatLogic.ON_TICKS) {
            lvl = SeatHeatLogic.step(st, input(tempC = -12f, seats = listOf(3, 2))).seatLevel
        }
        assertEquals(3, lvl)
        assertEquals(0, SeatHeatLogic.seatLevel(listOf(null, null)))
    }

    @Test
    fun heatingAlready_seatsUntouched_glassStillTurnsOn() {
        val st = SeatHeatLogic.State()
        // Сиденья уже греются вручную — автомат их не трогает, стекло включает.
        var glassFired = false
        repeat(SeatHeatLogic.ON_TICKS + 3) {
            val s = SeatHeatLogic.step(st, input(tempC = -12f, seats = listOf(2, 2)))
            assertFalse(s.writeSeatsOn)
            assertFalse(s.writeSeatsOff)
            if (s.writeGlassOn) glassFired = true
        }
        assertTrue(glassFired)
    }

    @Test
    fun defaultThresholds_whenSettingsAbsent() {
        val st = SeatHeatLogic.State()
        val s = SeatHeatLogic.step(st, input(tempC = -20f, seatTh = null, glassTh = null))
        assertEquals(SeatHeatLogic.DEFAULT_SEAT_TH, s.effectiveSeatThreshold)
        assertEquals(SeatHeatLogic.DEFAULT_GLASS_TH, s.effectiveGlassThreshold)
    }
}