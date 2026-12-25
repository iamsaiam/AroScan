package com.aroet.aroscan.core.scanning

/** Small offline calculator for user-reviewed OCR expressions. */
object FormulaCalculator {
    fun evaluate(expression: String): Double {
        val source = expression.replace("×", "*").replace("÷", "/").replace("−", "-").replace(" ", "").trimEnd('=')
        require(source.length <= 500) { "The expression is too long." }
        var position = 0
        var depth = 0
        fun number(): Double {
            val start = position
            while (position < source.length && (source[position].isDigit() || source[position] == '.')) position++
            return source.substring(start, position).toDoubleOrNull() ?: error("Expected a number at position " + (start + 1))
        }
        lateinit var sum: () -> Double
        lateinit var power: () -> Double
        fun atom(): Double {
            require(++depth <= 60) { "Too many nested brackets." }
            try {
                if (position < source.length && source[position] in "+-") {
                    val sign = source[position++]; val value = power()
                    return if (sign == '-') -value else value
                }
                if (position < source.length && source[position] == '(') {
                    position++; val result = sum()
                    require(position < source.length && source[position++] == ')') { "Missing closing bracket." }
                    return result
                }
                return number()
            } finally { depth-- }
        }
        power = {
            val first = atom()
            if (position < source.length && source[position] == '^') { position++; Math.pow(first, power()) } else first
        }
        fun product(): Double {
            var result = power()
            while (position < source.length && source[position] in "*/") {
                val operator = source[position++]; val value = power()
                if (operator == '/') require(value != 0.0) { "Division by zero." }
                result = if (operator == '*') result * value else result / value
            }
            return result
        }
        sum = {
            var result = product()
            while (position < source.length && source[position] in "+-") {
                val operator = source[position++]; val value = product()
                result = if (operator == '+') result + value else result - value
            }
            result
        }
        val result = sum()
        require(position == source.length && result.isFinite()) { "Use numbers, brackets and + − × ÷ ^. Check the recognized expression first." }
        return result
    }
}
