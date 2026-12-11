package com.salespipeline.dialer.core

/** Plain text helpers for phone numbers. No Android classes here, so they can be unit tested. */
object PhoneNumbers {
    const val MIN_DIGITS = 3
    const val MAX_DIGITS = 15

    fun digits(text: String): String = text.filter { it in '0'..'9' }

    /** Keeps digits and one leading "+". Everything else (spaces, brackets, letters) is dropped. */
    fun clean(text: String): String {
        val t = text.trim()
        return (if (t.startsWith("+")) "+" else "") + digits(t)
    }

    /** Only real numbers. Codes with * or # can change phone settings, so this app never dials them. */
    fun isCallable(text: String): Boolean = digits(clean(text)).length in MIN_DIGITS..MAX_DIGITS

    /** Same person? Compares the last 10 digits, so +91 and a leading 0 do not matter. */
    fun same(a: String, b: String): Boolean {
        val x = digits(a)
        val y = digits(b)
        if (x.length < 7 || y.length < 7) return x.isNotEmpty() && x == y
        val n = minOf(10, x.length, y.length)
        return x.takeLast(n) == y.takeLast(n)
    }

    /** "+919876543210" → "+91 98765 43210"; other lengths stay as typed. */
    fun pretty(number: String): String {
        val d = digits(number)
        return when {
            d.length == 10 -> "${d.take(5)} ${d.drop(5)}"
            d.length == 12 && d.startsWith("91") -> "+91 ${d.substring(2, 7)} ${d.drop(7)}"
            else -> number
        }
    }
}
