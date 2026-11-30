package vn.mrsbi.handout.data

import java.time.LocalDate
import java.time.YearMonth

/** One session as shown on a given day: generated from a class schedule, possibly moved or already taught. */
data class Occurrence(val group: ClassGroup, val originalDay: Long, val day: Long, val startMinute: Int, val record: SessionRecord?) {
    /** Length of the session as scheduled on its original weekday. */
    val durationMin get() = group.timeOn(LocalDate.ofEpochDay(originalDay).dayOfWeek.value).duration
    val done get() = record?.done == true
    val moved get() = record != null && record.day != originalDay
    val key get() = group.id + "@" + originalDay
}

/** Fee line of the month: one per student (personal classes) or one per center class. */
data class FeeLine(val key: String, val title: String, val subtitle: String, val present: Int, val absent: Int, val amount: Long, val paidAt: Long?)

/** What one student still owes, counted by session across months. */
data class Debt(val student: Student, val present: List<SessionRecord>, val absent: List<SessionRecord>, val amount: Long, val bill: Bill?) {
    val count get() = present.size
}

data class MonthSummary(val lines: List<FeeLine>) {
    val total get() = lines.sumOf { it.amount }
    val paid get() = lines.filter { it.paidAt != null }.sumOf { it.amount }
    val unpaid get() = total - paid
}

/** Pure rules (no Android): which sessions fall on a day, what a taught session earns, the month's fee lines. */
object Rules {
    fun scheduledOn(group: ClassGroup, day: Long): Boolean {
        if (group.archived) return false
        if (!group.repeat) return day == group.startDay
        if (day < group.startDay || (group.endDay != null && day > group.endDay)) return false
        return LocalDate.ofEpochDay(day).dayOfWeek.value in group.weekdays
    }

    fun occurrencesOn(data: AppData, day: Long): List<Occurrence> {
        val byKey = data.sessions.associateBy { it.classId + "@" + it.originalDay }
        val classes = data.classes.associateBy { it.id }
        val result = mutableListOf<Occurrence>()
        for (group in data.classes) {
            if (!scheduledOn(group, day)) continue
            val record = byKey[group.id + "@" + day]
            if (record != null && record.day != day) continue   // postponed to another day
            result += Occurrence(group, day, day, record?.startMinute ?: group.timeOn(LocalDate.ofEpochDay(day).dayOfWeek.value).start, record)
        }
        for (record in data.sessions) {   // sessions moved onto this day
            if (record.day != day || record.originalDay == day) continue
            val group = classes[record.classId] ?: continue
            result += Occurrence(group, record.originalDay, day, record.startMinute, record)
        }
        return result.sortedBy { it.startMinute }
    }

    /** The first session after [day] (looking ahead up to [days] days), for the "next class" card on a free day. */
    fun nextOccurrence(data: AppData, day: Long, days: Int = 60): Occurrence? =
        (1..days).asSequence().map { day + it }.firstNotNullOfOrNull { d -> occurrencesOn(data, d).firstOrNull() }

    private fun overlaps(aStart: Int, aLen: Int, bStart: Int, bLen: Int) = aStart < bStart + bLen && bStart < aStart + aLen

    /** Keys of the sessions on one day that overlap another session that day. */
    fun clashing(list: List<Occurrence>): Set<String> = list.filter { a ->
        list.any { b -> b.key != a.key && overlaps(a.startMinute, a.durationMin, b.startMinute, b.durationMin) }
    }.map { it.key }.toSet()

    /**
     * First session of another class that [group] would overlap, looking [days] days ahead from [from]
     * (used before saving a class so double bookings are caught up front).
     */
    fun findClash(data: AppData, group: ClassGroup, from: Long, days: Int = 56): Occurrence? {
        val others = data.copy(classes = data.classes.filter { it.id != group.id })
        val start = maxOf(from, group.startDay)
        for (day in start until start + days) {
            if (!scheduledOn(group, day)) continue
            val t = group.timeOn(LocalDate.ofEpochDay(day).dayOfWeek.value)
            occurrencesOn(others, day).firstOrNull { overlaps(t.start, t.duration, it.startMinute, it.durationMin) }?.let { return it }
            if (!group.repeat) break
        }
        return null
    }

    /** What a session earns when marked done with these absent students. */
    fun charges(group: ClassGroup, absent: Set<String>, guests: Map<String, Long> = emptyMap()): Map<String, Long> =
        if (group.type == ClassType.CENTER) mapOf(SessionRecord.CENTER_KEY to group.centerFee)
        else (group.members.associate { it.studentId to it.fee } + guests).filterKeys { it !in absent }

    fun earned(record: SessionRecord) = if (record.done) record.charges.values.sum() else 0L

    fun monthKey(month: YearMonth) = month.toString()   // yyyy-MM

    fun inMonth(day: Long, month: YearMonth) = YearMonth.from(LocalDate.ofEpochDay(day)) == month

    fun monthSummary(data: AppData, month: YearMonth): MonthSummary {
        val done = data.sessions.filter { it.done && inMonth(it.day, month) }
        val classes = data.classes.associateBy { it.id }
        val paid = data.payments.filter { it.month == monthKey(month) }.associate { it.key to it.paidAt }
        val lines = mutableListOf<FeeLine>()
        for (student in data.students) {
            var present = 0; var absent = 0; var amount = 0L
            val classNames = linkedSetOf<String>()
            for (record in done) {
                val group = classes[record.classId] ?: continue
                val involved = student.id in record.charges || student.id in record.absent
                if (group.type != ClassType.PERSONAL || !involved) continue
                classNames += group.name
                if (student.id in record.absent) absent++ else if (student.id in record.charges) { present++; amount += record.charges.getValue(student.id) }
            }
            if (present + absent == 0) continue
            val key = "s:" + student.id
            val settled = data.paidThrough[student.id]
            val allSettled = settled != null && present > 0 && done.none { classes[it.classId]?.type == ClassType.PERSONAL && student.id in it.charges && student.id !in it.absent && it.day > settled.upto }
            lines += FeeLine(key, student.name, classNames.joinToString(", "), present, absent, amount, paid[key] ?: if (allSettled) settled!!.at else null)
        }
        for (group in data.classes.filter { it.type == ClassType.CENTER }) {
            val taught = done.filter { it.classId == group.id }
            if (taught.isEmpty()) continue
            val key = "c:" + group.id
            lines += FeeLine(key, group.name, group.content.ifBlank { "Lớp trung tâm" }, taught.size, 0, taught.sumOf { earned(it) }, paid[key])
        }
        return MonthSummary(lines)
    }

    /** How the teacher addresses a child: the name without the family name ("Hoàng Đức Anh" → "Đức Anh"). */
    fun callName(full: String): String { val w = full.trim().split(Regex("\\s+")); return if (w.size >= 3) w.drop(1).joinToString(" ") else w.last() }

    /** Days of the month a fee line covers: (days present / taught, days absent), sorted. */
    fun lineDays(data: AppData, line: FeeLine, month: YearMonth): Pair<List<Long>, List<Long>> {
        val records = data.sessions.filter { it.done && inMonth(it.day, month) }
        return if (line.key.startsWith("s:")) {
            val id = line.key.removePrefix("s:")
            val classes = data.classes.associateBy { it.id }
            val mine = records.filter { classes[it.classId]?.type == ClassType.PERSONAL }
            Pair(mine.filter { id in it.charges && id !in it.absent }.map { it.day }.sorted(), mine.filter { id in it.absent }.map { it.day }.sorted())
        } else Pair(records.filter { it.classId == line.key.removePrefix("c:") }.map { it.day }.sorted(), emptyList())
    }

    /** "1, 4, 6/11"; across months "25, 27/10; 1, 4/11". Two sessions on one day are written "4 (2 buổi)". */
    fun dayList(days: List<Long>, month: YearMonth? = null): String {
        if (days.isEmpty()) return ""
        return days.groupBy { YearMonth.from(java.time.LocalDate.ofEpochDay(it)) }.toSortedMap().map { (m, inMonth) ->
            inMonth.groupBy { java.time.LocalDate.ofEpochDay(it).dayOfMonth }.toSortedMap().map { (d, l) -> if (l.size > 1) "$d (${l.size} buổi)" else "$d" }
                .joinToString(", ") + "/" + m.monthValue
        }.joinToString("; ")
    }

    /** Was this month's fee of the student already marked collected (month-based payments from before 0.4.3)? */
    private fun monthPaid(data: AppData, studentId: String, day: Long) =
        data.payments.any { it.key == "s:$studentId" && it.month == monthKey(YearMonth.from(java.time.LocalDate.ofEpochDay(day))) }

    /** Unpaid sessions of a student in personal classes (present, absent), oldest first; only up to [upto] when given. */
    fun owed(data: AppData, studentId: String, upto: Long? = null): Pair<List<SessionRecord>, List<SessionRecord>> {
        val classes = data.classes.associateBy { it.id }
        val from = data.paidThrough[studentId]?.upto ?: Long.MIN_VALUE
        val mine = data.sessions.filter { r -> r.done && r.day > from && (upto == null || r.day <= upto) &&
            classes[r.classId]?.type == ClassType.PERSONAL && !monthPaid(data, studentId, r.day) }.sortedWith(compareBy({ it.day }, { it.startMinute }))
        return Pair(mine.filter { studentId in it.charges && studentId !in it.absent }, mine.filter { studentId in it.absent })
    }

    /** Every student who still owes something (or has an open request), by given name. */
    fun debts(data: AppData): List<Debt> = data.students.mapNotNull { s ->
        val bill = data.bills[s.id]
        val (present, absent) = owed(data, s.id)
        if (present.isEmpty() && bill == null) null else Debt(s, present, absent, present.sumOf { it.charges[s.id] ?: 0 }, bill)
    }

    const val DEFAULT_BANK = "Ngân hàng Cake - Stk :0769156160- Nguyễn Linh Chi "

    /** "1980k" (or "1.950.500đ" when not a whole thousand). */
    fun kMoney(v: Long): String = if (v % 1000L == 0L) "${v / 1000}k" else "%,d".format(v).replace(',', '.') + "đ"

    /** Months the sessions fall in, oldest first: "7+8" (or "11" for one month). */
    fun monthsLabel(days: List<Long>, fallback: YearMonth): String {
        val ms = days.map { YearMonth.from(java.time.LocalDate.ofEpochDay(it)) }.distinct().sorted()
        return (if (ms.isEmpty()) listOf(fallback) else ms).joinToString("+") { it.monthValue.toString() }
    }

    /** Fee notice to a parent, in the wording the teacher uses (bank line editable in Settings). */
    fun parentMessage(name: String, sessions: Int, months: String, total: Long, bank: String = DEFAULT_BANK): String =
        "Dạ cháu chào cô/chú ạ.\n" +
            "Cháu xin phép gửi thông báo học phí tổng kết hết tháng $months\n" +
            "Tổng số buổi của $name : ${sessions}b\n" +
            "Tổng học phí: ${kMoney(total)}\n" +
            "Cháu nhờ cô/chú xem qua giúp cháu xem có nhầm lẫn hay sai sót gì không ạ. Cháu xin phép gửi thông tin tài khoản dưới đây:\n" +
            "[${bank.trim().ifEmpty { DEFAULT_BANK.trim() }}]. Cháu cảm ơn cô , chú nhiều ạ"

    /** Message for one student's open request: every unpaid session up to the request's day. */
    fun debtMessage(data: AppData, studentId: String, upto: Long, bank: String = DEFAULT_BANK): String {
        val student = data.students.first { it.id == studentId }
        val (present, _) = owed(data, studentId, upto)
        val total = present.sumOf { it.charges[studentId] ?: 0 }
        val fallback = YearMonth.from(java.time.LocalDate.ofEpochDay(upto))
        return parentMessage(callName(student.name), present.size, monthsLabel(present.map { it.day }, fallback), total, bank)
    }

    /** Month notice: to a parent (same wording as above) or to a centre (sessions with dates and total). */
    fun feeMessage(data: AppData, line: FeeLine, month: YearMonth, signature: String = "Cô Chi", bank: String = DEFAULT_BANK): String {
        if (line.key.startsWith("s:")) return parentMessage(callName(line.title), line.present, month.monthValue.toString(), line.amount, bank)
        val m = month.monthValue
        val records = data.sessions.filter { it.done && inMonth(it.day, month) }
        val prices = records.filter { it.classId == line.key.removePrefix("c:") }.map { earned(it) }
        val money = { v: Long -> "%,d".format(v).replace(',', '.') + "đ" }
        val (present, _) = lineDays(data, line, month)
        val count = "Tổng số buổi: ${line.present}" + (if (present.isNotEmpty()) " (${dayList(present, month)})" else "")
        val fee = if (prices.isNotEmpty() && prices.distinct().size == 1) "Học phí: ${line.present} buổi × ${money(prices.first())} = ${money(line.amount)}"
            else "Học phí: ${money(line.amount)}"
        val sign = signature.trim().let { if (it.isEmpty()) "" else " $it." }
        return "Chào trung tâm, cô gửi học phí tháng $m lớp ${line.title}:\n- $count\n- $fee\nCảm ơn ạ.$sign"
    }

    /** Taught sessions of one class in a month, oldest first. */
    fun classSessions(data: AppData, classId: String, month: YearMonth): List<SessionRecord> =
        data.sessions.filter { it.done && it.classId == classId && inMonth(it.day, month) }.sortedWith(compareBy({ it.day }, { it.startMinute }))

    /** Every taught session of one student in a month: day, class, present?, amount. */
    fun studentSessions(data: AppData, studentId: String, month: YearMonth): List<Triple<SessionRecord, ClassGroup, Boolean>> {
        val classes = data.classes.associateBy { it.id }
        return data.sessions.filter { it.done && inMonth(it.day, month) }.mapNotNull { record ->
            val group = classes[record.classId] ?: return@mapNotNull null
            when {
                studentId in record.absent -> Triple(record, group, false)
                studentId in record.charges -> Triple(record, group, true)
                else -> null
            }
        }.sortedBy { it.first.day }
    }
}
