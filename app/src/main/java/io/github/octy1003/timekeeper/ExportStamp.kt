package io.github.octy1003.timekeeper

import android.content.Context
import java.time.Instant

/** The app's version as Android knows it, e.g. 0.1.57. */
fun appVersion(context: Context): String =
    try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

/** One line about where an exported file came from. */
fun exportStamp(context: Context): String = "Timekeeper ${appVersion(context)}, exported ${Instant.now()}"

/** The same as two extra fields of an exported JSON file; importing ignores them. */
fun stampJson(context: Context, json: String): String =
    org.json.JSONObject(json)
        .put("exportedAt", Instant.now().toString())
        .put("appVersion", appVersion(context))
        .toString(2)
