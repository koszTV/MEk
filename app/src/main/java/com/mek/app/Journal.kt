package com.mek.app

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Dziennik próby, tylko na telefonie. Bez nazwisk, treści wiadomości, adresów rozmów i haseł. */
internal object Journal {
    private const val PREFS = "mek_journal"
    private const val KEY = "lines"
    private const val LIMIT = 120

    @Synchronized
    fun add(context: Context, text: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val line = SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(Date()) + "  " + text
        prefs.edit().putString(KEY, (read(context) + line).takeLast(LIMIT).joinToString("\n")).apply()
    }

    fun read(context: Context): List<String> = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() }

    fun clear(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
}
