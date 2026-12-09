package nl.roeicoach.storage

import okio.BufferedSource

/** iOS: Okio's `GzipSource` per lid, zie [gunzipMembersOkio] (in common, zodat het ook op de JVM getest wordt). */
actual fun gunzipTolerant(source: BufferedSource): GunzipResult = gunzipMembersOkio(source)
