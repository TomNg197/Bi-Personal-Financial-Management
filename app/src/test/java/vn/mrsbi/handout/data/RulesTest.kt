package vn.mrsbi.handout.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Spec acceptance: personal class of 4 (one with a discount) + a center class; one absence; postponing moves one session only. */
class RulesTest {
    private val monday = LocalDate.of(2026, 11, 2).toEpochDay()
    private val students = listOf(Student("a", "An", fee = 150_000), Student("b", "Bình", fee = 150_000), Student("c", "Chi", fee = 150_000), Student("d", "Dũng", fee = 150_000))
    private val personal = ClassGroup("p", "IELTS nhóm", type = ClassType.PERSONAL, weekdays = listOf(1, 3), startDay = monday,
        members = listOf(Member("a", 150_000), Member("b", 150_000), Member("c", 150_000), Member("d", 50_000)))
    private val center = ClassGroup("c", "Lớp trung tâm", type = ClassType.CENTER, centerFee = 300_000, weekdays = listOf(1), startDay = monday, startMinute = 8 * 60)
    private fun base() = AppData(students = students, classes = listOf(personal, center))

    private fun done(d: AppData, o: Occurrence, absent: Set<String>) = d.copy(sessions = d.sessions.filterNot { it.classId == o.group.id && it.originalDay == o.originalDay } +
        SessionRecord(o.group.id, o.originalDay, o.day, o.startMinute, done = true, absent = absent.toList(), charges = Rules.charges(o.group, absent)))

    @Test fun mondayHasBothClassesSortedByTime() {
        val list = Rules.occurrencesOn(base(), monday)
        assertEquals(listOf("c", "p"), list.map { it.group.id })
        assertTrue(Rules.occurrencesOn(base(), monday + 1).isEmpty())
    }

    @Test fun absentStudentIsNotChargedAndDiscountApplies() {
        var d = base()
        val (centerSession, personalSession) = Rules.occurrencesOn(d, monday)
        d = done(d, personalSession, setOf("b"))
        d = done(d, centerSession, emptySet())
        val summary = Rules.monthSummary(d, YearMonth.of(2026, 11))
        assertEquals(150_000L, summary.lines.first { it.key == "s:a" }.amount)
        assertEquals(0L, summary.lines.first { it.key == "s:b" }.amount)
        assertEquals(1, summary.lines.first { it.key == "s:b" }.absent)
        assertEquals(50_000L, summary.lines.first { it.key == "s:d" }.amount)
        assertEquals(300_000L, summary.lines.first { it.key == "c:c" }.amount)
        assertEquals(150_000L * 2 + 50_000 + 300_000, summary.total)
    }

    @Test fun postponeMovesOnlyThatSession() {
        val o = Rules.occurrencesOn(base(), monday).first { it.group.id == "p" }
        val d = base().copy(sessions = listOf(SessionRecord("p", o.originalDay, monday + 1, 19 * 60)))
        assertTrue(Rules.occurrencesOn(d, monday).none { it.group.id == "p" })
        assertEquals(19 * 60, Rules.occurrencesOn(d, monday + 1).single().startMinute)
        assertEquals(1, Rules.occurrencesOn(d, monday + 2).count { it.group.id == "p" })   // Wednesday unchanged
        assertEquals(1, Rules.occurrencesOn(d, monday + 7).count { it.group.id == "p" })   // next week unchanged
    }

    @Test fun oneOffClassOnlyOnItsDay() {
        val extra = ClassGroup("x", "Lớp bù", repeat = false, startDay = monday + 5)
        val d = base().copy(classes = base().classes + extra)
        assertEquals(1, Rules.occurrencesOn(d, monday + 5).count { it.group.id == "x" })
        assertEquals(0, Rules.occurrencesOn(d, monday + 12).count { it.group.id == "x" })
    }

    @Test fun paidMarksSplitTotals() {
        var d = base()
        d = done(d, Rules.occurrencesOn(d, monday).first { it.group.id == "c" }, emptySet())
        d = d.copy(payments = listOf(Payment("2026-11", "c:c", 1L)))
        val s = Rules.monthSummary(d, YearMonth.of(2026, 11))
        assertEquals(300_000L, s.paid); assertEquals(0L, s.unpaid)
    }

    @Test fun guestJoinsOneSessionAndIsCharged() {
        val o = Rules.occurrencesOn(base(), monday).first { it.group.id == "p" }
        val guest = Student("g", "Giang", fee = 120_000)
        var d = base().copy(students = students + guest)
        val charges = Rules.charges(o.group, setOf("a"), mapOf("g" to 120_000L))
        d = d.copy(sessions = listOf(SessionRecord("p", o.originalDay, o.day, o.startMinute, done = true, absent = listOf("a"), charges = charges, guests = mapOf("g" to 120_000L))))
        val s = Rules.monthSummary(d, YearMonth.of(2026, 11))
        assertEquals(120_000L, s.lines.first { it.key == "s:g" }.amount)
        assertEquals(0L, s.lines.first { it.key == "s:a" }.amount)
        assertEquals(150_000L * 2 + 50_000 + 120_000, s.total)
    }

    @Test fun eachWeekdayCanHaveItsOwnTime() {
        val g = personal.copy(weekdays = listOf(2, 5), startMinute = 18 * 60, durationMin = 90, dayTimes = mapOf(5 to DayTime(9 * 60, 120)))
        val d = base().copy(classes = listOf(g))
        val tue = Rules.occurrencesOn(d, monday + 1).single()
        val fri = Rules.occurrencesOn(d, monday + 4).single()
        assertEquals(18 * 60, tue.startMinute); assertEquals(90, tue.durationMin)
        assertEquals(9 * 60, fri.startMinute); assertEquals(120, fri.durationMin)
    }

    @Test fun studentsSortByGivenName() {
        val names = listOf("Bùi Hà My", "Trần Bảo Ngọc", "Nguyễn Minh An", "Vũ Minh Quân", "Lê Gia Huy", "Đỗ Thảo Vy", "Hoàng Đức Anh", "Phạm Khánh Linh")
        assertEquals(listOf("An", "Anh", "Huy", "Linh", "My", "Ngọc", "Quân", "Vy"),
            names.sortedWith(vn.mrsbi.handout.util.Format.byGivenName).map { it.substringAfterLast(' ') })
    }

    @Test fun feeMessageForParentAndCentre() {
        var d = base()
        val (centerSession, personalSession) = Rules.occurrencesOn(d, monday)
        d = done(d, personalSession, setOf("b"))
        d = done(d, centerSession, emptySet())
        val month = YearMonth.of(2026, 11)
        val lines = Rules.monthSummary(d, month).lines
        val dm = java.time.LocalDate.ofEpochDay(monday).dayOfMonth
        assertEquals("Chào phụ huynh bạn An, cô gửi học phí tháng 11 của con:\n- Tổng số buổi: 1 ($dm/11)\n- Học phí: 1 buổi × 150.000đ = 150.000đ\nCảm ơn phụ huynh ạ. Cô Chi.", Rules.feeMessage(d, lines.first { it.key == "s:a" }, month))
        assertEquals("Chào phụ huynh bạn Bình, cô gửi học phí tháng 11 của con:\n- Tổng số buổi: 0\n- Học phí: 0đ\n- Vắng: 1 buổi ($dm/11)\nCảm ơn phụ huynh ạ. Cô Chi.", Rules.feeMessage(d, lines.first { it.key == "s:b" }, month))
        assertEquals("Chào trung tâm, cô gửi học phí tháng 11 lớp Lớp trung tâm:\n- Tổng số buổi: 1 ($dm/11)\n- Học phí: 1 buổi × 300.000đ = 300.000đ\nCảm ơn ạ. Cô Chi.", Rules.feeMessage(d, lines.first { it.key == "c:c" }, month))
        assertEquals("Đức Anh", Rules.callName("Hoàng Đức Anh")); assertEquals("My", Rules.callName("Hà My"))
    }

    @Test fun debtCountsUnpaidSessionsAcrossMonths() {
        var d = base()
        // personal class meets Mon + Wed: 28/10 (Wed, October), 2/11 (Mon), 4/11 (Wed)
        val oct28 = LocalDate.of(2026, 10, 28).toEpochDay()
        val pOct = Rules.occurrencesOn(d.copy(classes = listOf(personal.copy(startDay = oct28))), oct28).first()
        d = d.copy(classes = listOf(personal.copy(startDay = oct28), center))
        d = done(d, pOct, setOf("b"))
        d = done(d, Rules.occurrencesOn(d, monday).first { it.group.id == "p" }, emptySet())
        d = done(d, Rules.occurrencesOn(d, monday + 2).first { it.group.id == "p" }, emptySet())
        val an = Rules.debts(d).first { it.student.id == "a" }
        assertEquals(3, an.count); assertEquals(450_000L, an.amount)
        assertEquals("Chào phụ huynh bạn Bình, cô gửi học phí của con:\n- Tổng số buổi: 2 (2, 4/11)\n- Học phí: 2 buổi × 150.000đ = 300.000đ\n- Vắng: 1 buổi (28/10)\nCảm ơn phụ huynh ạ. Cô Chi.",
            Rules.debtMessage(d, "b", monday + 2))
        assertEquals("Chào phụ huynh bạn An, cô gửi học phí của con:\n- Tổng số buổi: 3 (28/10; 2, 4/11)\n- Học phí: 3 buổi × 150.000đ = 450.000đ\nCảm ơn phụ huynh ạ. Cô Chi.",
            Rules.debtMessage(d, "a", monday + 2))
        // paid up to 2/11 → only 4/11 left; the November line is not shown as paid yet
        d = d.copy(paidThrough = mapOf("a" to Settled(monday, 1L)))
        assertEquals(1, Rules.debts(d).first { it.student.id == "a" }.count)
        assertEquals(null, Rules.monthSummary(d, YearMonth.of(2026, 11)).lines.first { it.key == "s:a" }.paidAt)
        // everything settled → no debt, November line counts as paid
        d = d.copy(paidThrough = mapOf("a" to Settled(monday + 2, 7L)))
        assertTrue(Rules.debts(d).none { it.student.id == "a" })
        assertEquals(7L, Rules.monthSummary(d, YearMonth.of(2026, 11)).lines.first { it.key == "s:a" }.paidAt)
        // a month marked paid the old way is not owed again
        d = d.copy(paidThrough = emptyMap(), payments = listOf(Payment("2026-10", "s:a", 5L)))
        assertEquals(2, Rules.debts(d).first { it.student.id == "a" }.count)
    }

    @Test fun dayListGroupsSameDay() {
        val m = YearMonth.of(2026, 11); val d = { n: Int -> m.atDay(n).toEpochDay() }
        assertEquals("1, 4 (2 buổi), 6/11", Rules.dayList(listOf(d(6), d(4), d(1), d(4)), m))
        assertEquals("", Rules.dayList(emptyList(), m))
        assertEquals("25, 27/10; 1/11", Rules.dayList(listOf(d(1), LocalDate.of(2026, 10, 27).toEpochDay(), LocalDate.of(2026, 10, 25).toEpochDay())))
    }

    @Test fun nextClassAfterAFreeDay() {
        val next = Rules.nextOccurrence(base(), monday + 3)   // Thursday → next is Monday 8:00 centre class
        assertEquals(monday + 7, next!!.day)
        assertEquals("c", next.group.id)
    }

    @Test fun clashesAreFoundBeforeSaving() {
        val clashing = ClassGroup("x", "Bù", weekdays = listOf(1), startMinute = 8 * 60 + 30, durationMin = 60, startDay = monday)
        assertEquals("c", Rules.findClash(base(), clashing, monday)!!.group.id)
        val free = clashing.copy(startMinute = 12 * 60)
        assertEquals(null, Rules.findClash(base(), free, monday))
        val d = base().copy(classes = base().classes + clashing)
        assertEquals(setOf("c@$monday", "x@$monday"), Rules.clashing(Rules.occurrencesOn(d, monday)))
    }
}
