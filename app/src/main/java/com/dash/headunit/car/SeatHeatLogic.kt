package com.dash.headunit.car

/**
 * Чистая логика «автопрогрева по забортной температуре» ([SeatHeatAuto]):
 * когда включать подогревы сидений и обогрев лобового, как быстро выключать.
 * Без Android-зависимостей — всё тестируется на JVM (SeatHeatAutoTest).
 *
 * Пороги задаёт пользователь вручную, два независимых:
 * - сиденья: включение при t <= порога, выключение при t >= порога + запас;
 * - лобовое стекло: свой порог, свой запас.
 *
 * Включение/выключение каждой цели — отдельный отсчёт тиков
 * ([ON_TICKS] / [OFF_TICKS], тик = один опрос CarHub, 5 с): условие должно
 * держаться непрерывно, прерывание сбрасывает счётчик. Гистерезис [MARGIN]:
 * в полосе (порог, порог+запас] цель не переключается — дёргаться между
 * «вкл» и «выкл» на границе порога машина не будет.
 *
 * Сиденья пишутся абсолютным уровнем: максимум из текущего состояния машины
 * (1..[DEFAULT_LEVELS]); если подогрев уже шёл выше настроенного уровня —
 * его не трогаем. Обогрев стекла пишется только из выключенного (toggle-ячейка
 * 16,53: повторная запись «вкл» может выключить) — см. [SeatHeatAuto].
 */
object SeatHeatLogic {

    /** Решение автомата для одного тика; все флаги независимы. */
    data class Step(
        /** Сиденья пора включить на уровень [seatLevel]. */
        val writeSeatsOn: Boolean = false,
        /** Сиденья пора выключить. */
        val writeSeatsOff: Boolean = false,
        /** Стекло пора включить. */
        val writeGlassOn: Boolean = false,
        /** Стекло пора выключить. */
        val writeGlassOff: Boolean = false,
        /** Уровень для записи сидений: максимум текущего, 1..[DEFAULT_LEVELS]. */
        val seatLevel: Int = 0,
        val effectiveSeatThreshold: Float = DEFAULT_SEAT_TH,
        val effectiveGlassThreshold: Float = DEFAULT_GLASS_TH
    )

    const val MARGIN = 2f // °C запаса над порогом до выключения
    const val DEFAULT_LEVELS = 3 // максимум ступеней подогрева сидений
    internal const val ON_TICKS = 6 // ~30 с непрерывно ниже порога
    internal const val OFF_TICKS = 12 // ~1 мин непрерывно выше порога+запаса
    internal const val DEFAULT_SEAT_TH = 5f // °C, если настройка не задана
    internal const val DEFAULT_GLASS_TH = 8f

    /** Вход тика: состояние машины и настройки. */
    data class Input(
        val engineOn: Boolean,
        val tempC: Float?,
        /** Текущие уровни подогрева сидений водителя/пассажира (Desay 0,95/0,96). */
        val seats: List<Int?>,
        /** Обогрев лобового сейчас (Desay 16,65). */
        val glassOn: Boolean?,
        /** Настроенные пороги °C; null = не задан (дефолт). */
        val seatTh: Float?,
        val glassTh: Float?
    )

    /** Память автомата на процесс: счётчики ожидания по каждой цели. */
    class State {
        var onWaitSeats = 0
        var offWaitSeats = 0
        var onWaitGlass = 0
        var offWaitGlass = 0

        /** Тики suppressing-окна после записи: ClimateHub обновляется не сразу. */
        var suppressTicks = 0

        fun reset() {
            onWaitSeats = 0; offWaitSeats = 0
            onWaitGlass = 0; offWaitGlass = 0
            suppressTicks = 0
        }

        /** Вызывать после записи в шину: [ticks] тиков ничего не решать. */
        fun suppress(ticks: Int = SUPPRESS_TICKS) {
            suppressTicks = maxOf(suppressTicks, ticks)
        }
    }

    const val SUPPRESS_TICKS = 6 // ~30 с: ClimateControl.sendOff проверяет до 25 с

    /**
     * Шаг автомата. Вызывается каждый тик опроса ([CarHub]), НЕ с главного
     * потока. Возвращает флаги записи; все false — ничего не пишем.
     */
    fun step(state: State, i: Input): Step {
        val seatTh = i.seatTh ?: DEFAULT_SEAT_TH
        val glassTh = i.glassTh ?: DEFAULT_GLASS_TH
        val level = seatLevel(i.seats)
        if (!i.engineOn || i.tempC == null) {
            state.reset()
            return Step(seatLevel = level, effectiveSeatThreshold = seatTh,
                effectiveGlassThreshold = glassTh)
        }
        // После записи ClimateHub обновляется не сразу (sendOff проверяет до
        // 25 с): в окне suppress ничего не решаем, иначе повторная запись.
        if (state.suppressTicks > 0) {
            state.suppressTicks--
            return Step(seatLevel = level, effectiveSeatThreshold = seatTh,
                effectiveGlassThreshold = glassTh)
        }
        val t = i.tempC

        // --- Сиденья ---
        var seatsOn = false
        var seatsOff = false
        val seatsWanted = t <= seatTh
        val seatsHeating = i.seats.any { (it ?: 0) > 0 }
        when {
            seatsWanted && !seatsHeating -> {
                state.offWaitSeats = 0
                if (state.onWaitSeats++ >= ON_TICKS - 1) {
                    state.onWaitSeats = 0
                    seatsOn = true
                }
            }
            !seatsWanted && seatsHeating && t > seatTh + MARGIN -> {
                state.onWaitSeats = 0
                if (state.offWaitSeats++ >= OFF_TICKS - 1) {
                    state.offWaitSeats = 0
                    seatsOff = true
                }
            }
            else -> {
                state.onWaitSeats = 0
                state.offWaitSeats = 0
            }
        }

        // --- Лобовое стекло ---
        var glassOn = false
        var glassOff = false
        val glassWanted = t <= glassTh
        val glassHeating = i.glassOn == true
        when {
            glassWanted && !glassHeating -> {
                state.offWaitGlass = 0
                if (state.onWaitGlass++ >= ON_TICKS - 1) {
                    state.onWaitGlass = 0
                    glassOn = true
                }
            }
            !glassWanted && glassHeating && t > glassTh + MARGIN -> {
                state.onWaitGlass = 0
                if (state.offWaitGlass++ >= OFF_TICKS - 1) {
                    state.offWaitGlass = 0
                    glassOff = true
                }
            }
            else -> {
                state.onWaitGlass = 0
                state.offWaitGlass = 0
            }
        }

        return Step(
            writeSeatsOn = seatsOn, writeSeatsOff = seatsOff,
            writeGlassOn = glassOn, writeGlassOff = glassOff,
            seatLevel = level,
            effectiveSeatThreshold = seatTh, effectiveGlassThreshold = glassTh
        )
    }

    /** Уровень подогрева: максимум текущего, но не больше [DEFAULT_LEVELS]. */
    internal fun seatLevel(seats: List<Int?>): Int =
        (seats.filterNotNull().maxOrNull() ?: 0).coerceIn(0, DEFAULT_LEVELS)
}