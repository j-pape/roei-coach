package nl.roeicoach.ui

import android.content.Context

/** De versienaam van de app (voor Home, Help en de ergometer-log); leeg als die niet te lezen is. */
fun appVersion(ctx: Context): String = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
