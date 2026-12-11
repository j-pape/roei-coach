package nl.roeicoach.ui

import android.content.Context

/** The version name of the app (for Home, Help and the ergometer log); empty if it cannot be read. */
fun appVersion(ctx: Context): String = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
