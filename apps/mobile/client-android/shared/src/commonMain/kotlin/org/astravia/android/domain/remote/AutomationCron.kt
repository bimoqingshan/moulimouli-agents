package org.astravia.android.domain.remote

/** Five editable fields. The desktop scheduler alone decides whether and when the plan can run. */
class AutomationCron private constructor(
    private val expression: String,
    private val fields: List<MatchResult>,
) {
    enum class Field(val values: IntRange) {
        Minute(0..59), Hour(0..23), Day(1..31), Month(1..12), Weekday(0..6),
    }

    val normalized: String get() = fields.joinToString(" ") { it.value }

    operator fun get(field: Field): String = fields[field.ordinal].value

    /** Empty means any value. Null leaves this field editable only as text. */
    fun selection(field: Field): Set<Int>? {
        val token = this[field]
        if (token == "*") return emptySet()
        val result = mutableSetOf<Int>()
        for (part in token.split(',')) {
            val (first, last, stride) = numericPart.matchEntire(part)?.destructured ?: return null
            val step = if (stride.isEmpty()) 1 else stride.toIntOrNull() ?: return null
            if (first == "*" && last.isNotEmpty()) return null
            val start = if (first == "*") field.values.first else first.toIntOrNull() ?: return null
            val end = when {
                last.isNotEmpty() -> last.toIntOrNull() ?: return null
                first == "*" || stride.isNotEmpty() -> field.values.last
                else -> start
            }
            val limit = if (field == Field.Weekday) 7 else field.values.last
            if (step < 1 || start < field.values.first || start > end || end > limit) return null
            for (value in start..end step step) result.add(if (field == Field.Weekday) value % 7 else value)
        }
        return result
    }

    val matchesEitherDay: Boolean
        get() = selection(Field.Day)?.isNotEmpty() == true && selection(Field.Weekday)?.isNotEmpty() == true

    fun replacing(field: Field, values: Set<Int>): String? {
        val current = selection(field) ?: return null
        if (values.any { it !in field.values }) return null
        if (values == current) return expression
        return expression.replaceRange(fields[field.ordinal].range, format(values))
    }

    companion object {
        private val token = Regex("""[^\s\p{Z}]+""")
        private val numericPart = Regex("""(\*|[0-9]+)(?:-([0-9]+))?(?:/([0-9]+))?""")

        fun parse(expression: String): AutomationCron? {
            val fields = token.findAll(expression).toList()
            if (fields.size != Field.entries.size) return null
            return AutomationCron(expression, fields)
        }

        private fun format(values: Set<Int>): String {
            if (values.isEmpty()) return "*"
            val sorted = values.sorted()
            val parts = mutableListOf<String>()
            var i = 0
            while (i < sorted.size) {
                val start = i
                while (i < sorted.lastIndex && sorted[i + 1] == sorted[i] + 1) i++
                if (i - start >= 2) parts.add("${sorted[start]}-${sorted[i]}")
                else for (index in start..i) parts.add(sorted[index].toString())
                i++
            }
            return parts.joinToString(",")
        }
    }
}
