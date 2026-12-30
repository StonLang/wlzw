package com.wlzw.toolbox.feature.tools.fiber

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FiberMathTest {

    @Test
    fun dbmToMw_matchesReferencePoints() {
        assertEquals(1.0, FiberMath.dbmToMw(0.0), 0.0001)
        assertEquals(10.0, FiberMath.dbmToMw(10.0), 0.0001)
        assertEquals(0.001, FiberMath.dbmToMw(-30.0), 0.000001)
        assertEquals(0.0158, FiberMath.dbmToMw(-18.0), 0.0001)
    }

    @Test
    fun mwToDbm_is_inverse_of_dbmToMw() {
        listOf(-30.0, -24.0, -18.0, -8.0, 0.0, 3.0).forEach { dbm ->
            assertEquals(dbm, FiberMath.mwToDbm(FiberMath.dbmToMw(dbm)), 0.0001)
        }
        assertTrue(FiberMath.mwToDbm(0.0).isInfinite() || FiberMath.mwToDbm(0.0).isNaN())
    }

    @Test
    fun judgeRx_levels() {
        assertEquals(Level.STRONG, FiberMath.judgeRx(-5.0, PonStandard.GPON).level)
        assertEquals(Level.GOOD, FiberMath.judgeRx(-18.0, PonStandard.GPON).level)
        assertEquals(Level.MARGINAL, FiberMath.judgeRx(-25.0, PonStandard.GPON).level)
        assertEquals(Level.WEAK, FiberMath.judgeRx(-28.0, PonStandard.GPON).level)
        assertEquals(Level.DEAD, FiberMath.judgeRx(-40.0, PonStandard.GPON).level)
    }

    @Test
    fun budget_sums_every_loss_line() {
        val result = FiberMath.budget(
            BudgetInput(
                txPower = 3.0,
                distanceKm = 1.0,
                attenuationPerKm = 0.28,
                splices = 2,
                connectors = 2,
                splitterLoss = 10.5,
                margin = 3.0
            )
        )
        // 0.28 + 0.2 + 1.0 + 10.5 + 3.0
        assertEquals(14.98, result.totalLoss, 0.001)
        assertEquals(3.0 - 14.98, result.rxPower, 0.001)
        assertEquals(5, result.lines.size)
        assertEquals(result.lines.sumOf { it.loss }, result.totalLoss, 0.000001)
    }
}
