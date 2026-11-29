package dz.sntp.market.util

import android.content.Context

/**
 * The language the app's own strings are in.
 *
 * This build ships `values/` (Arabic) and `values-fr/`. A phone set to English
 * therefore shows Arabic while its locale is "en", so any code that formats a
 * name or a date from the raw device locale can print English inside an Arabic
 * screen. Everything that is not French resolves to Arabic, which is exactly how
 * the resources resolve.
 *
 * [Context.getResources] can hand back an empty locale list on an unusual
 * configuration; indexing it blindly crashed those phones instead of falling
 * back to the language the strings are actually in.
 */
fun appLanguage(context: Context): String {
    val locales = context.resources.configuration.locales
    val tag = if (locales.isEmpty) "" else locales[0].language
    return if (tag == "fr") "fr" else "ar"
}
