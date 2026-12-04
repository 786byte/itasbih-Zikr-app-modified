package com.zikr.ring.logic

import com.zikr.ring.data.DebtRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DebtLogicTest {
    private val plan = listOf(PlanItem(1, "Astaghfirullah", 1000), PlanItem(2, "Salawat", 1000), PlanItem(3, "Alhamdulillah", 1000))
    private fun row(z: Long, day: String, amount: Int, kind: String = "shortfall", id: Long = 0) =
        DebtRow(id = id, zikrId = z, zikrName = "z$z", day = day, amount = amount, kind = kind)

    @Test fun midnightCreatesOneShortfallRowPerZikr() {
        // 900 done of 1000 -> 100 debt; finished zikr creates nothing; untouched zikr -> full target
        val rows = DebtLogic.shortfalls("2026-12-03", plan, mapOf(1L to 900, 2L to 1000))
        assertEquals(listOf(1L to 100, 3L to 1000), rows.map { it.zikrId to it.amount })
        assertEquals("2026-12-03", rows[0].day)
    }

    @Test fun daysToCloseRespectsStartAndLastClosed() {
        assertEquals(listOf("2026-12-03"), DebtLogic.daysToClose("2026-12-02", "2026-11-01", "2026-12-04"))
        // after a few days without opening the app, every missed day is closed
        assertEquals(listOf("2026-12-01", "2026-12-02", "2026-12-03"), DebtLogic.daysToClose("2026-11-30", "2026-11-01", "2026-12-04"))
        // debt start date: older days never create debt
        assertEquals(listOf("2026-12-03"), DebtLogic.daysToClose(null, "2026-12-03", "2026-12-04"))
        // nothing to close on the same day
        assertEquals(emptyList<String>(), DebtLogic.daysToClose("2026-12-03", "2026-12-01", "2026-12-04"))
    }

    @Test fun extraPaysOldestDebtFirstAcrossZikr() {
        val byZikr = mapOf(
            1L to listOf(row(1, "2026-12-02", 100), row(1, "2026-12-03", 300)),
            3L to listOf(row(3, "2026-12-01", 50)),
        )
        // 50 to the oldest (zikr 3, 1 Dec), then 100 (zikr 1, 2 Dec), then 30 of 3 Dec
        assertEquals(mapOf(3L to 50, 1L to 130), DebtLogic.payOldest(180, byZikr))
        // more than the total debt: only the debt is used
        assertEquals(450, DebtLogic.payOldest(10_000, byZikr).values.sum())
    }

    @Test fun outstandingIsFifo() {
        val rows = listOf(row(1, "2026-12-01", 100, id = 1), row(1, "2026-12-02", 200, id = 2), row(1, "2026-12-03", -150, "extra", id = 3))
        assertEquals(listOf("2026-12-02" to 150), DebtLogic.outstanding(rows))
        assertEquals(150, DebtLogic.total(rows))
    }

    @Test fun editAndForgive() {
        val rows = listOf(row(1, "2026-12-01", 100), row(1, "2026-12-02", 200))
        assertEquals(-50, DebtLogic.setTo(rows, 250, 1, "z", "2026-12-03")!!.amount)
        assertEquals(200, DebtLogic.setTo(rows, 500, 1, "z", "2026-12-03")!!.amount)
        val forgive = DebtLogic.setTo(rows, 0, 1, "z", "2026-12-03", kind = "forgive")!!
        assertEquals(0, DebtLogic.total(rows + forgive))
        assertNull(DebtLogic.setTo(rows, 300, 1, "z", "2026-12-03"))
    }

    @Test fun leftByRowPaysOldestRowFirst() {
        val rows = listOf(
            DebtRow(1, 1, "D", "2026-12-03", 100, "shortfall"),
            DebtRow(2, 1, "D", "2026-12-04", 250, "shortfall"),
            DebtRow(3, 1, "D", "2026-12-04", -130, "payment"),
        )
        assertEquals(mapOf(1L to 0, 2L to 220), DebtLogic.leftByRow(rows))
    }

    @Test fun loweringAPaidRowDoesNotSwallowFutureDebt() {
        // 3 Dec: 100 fully paid, then the row is edited down to 40 -> ledger sum -60
        val rows = listOf(DebtRow(1, 1, "D", "2026-12-03", 40, "shortfall"), DebtRow(2, 1, "D", "2026-12-04", -100, "payment"))
        val b = DebtLogic.balance(rows, 1, "D", "2026-12-05")!!
        assertEquals(60, b.amount)
        val next = rows + b + DebtRow(4, 1, "D", "2026-12-05", 30, "shortfall")
        assertEquals(30, DebtLogic.total(next))
        assertEquals(null, DebtLogic.balance(listOf(DebtRow(1, 1, "D", "2026-12-03", 40, "shortfall")), 1, "D", "x"))
    }
}
