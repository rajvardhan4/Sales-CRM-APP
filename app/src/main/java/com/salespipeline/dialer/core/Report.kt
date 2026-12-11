package com.salespipeline.dialer.core

/** Helpers for the report the user shares. It must never contain a name or a phone number. */
object Report {
    private val ENDINGS = listOf(".m4a", ".mp3", ".amr", ".wav", ".aac", ".ogg", ".opus", ".3gp", ".3gpp", ".awb", ".mp4")

    /** "Call recording Asha_261211_101500.m4a" → "aaaa aaaaaaaaa aaaa_999999_999999.m4a": shows the pattern, not the person. */
    fun pattern(fileName: String): String {
        val ending = ENDINGS.firstOrNull { fileName.lowercase().endsWith(it) }.orEmpty()
        return fileName.dropLast(ending.length).map { if (it.isDigit()) '9' else if (it.isLetter()) 'a' else if (it in " _-.+()") it else '?' }.joinToString("") + ending
    }

    /** Some phones make one folder per contact inside the call folder: only the path up to the call folder is shown. */
    fun folder(path: String): String {
        val parts = path.trimEnd('/').split('/')
        val last = parts.indexOfLast { p -> listOf("call", "record").any { it in p.lowercase() } }
        return if (last < 0) "?" else parts.take(last + 1).joinToString("/")
    }
}
