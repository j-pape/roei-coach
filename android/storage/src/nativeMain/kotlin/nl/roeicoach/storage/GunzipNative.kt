package nl.roeicoach.storage

import okio.BufferedSource

/** iOS: Okio's `GzipSource` per member, see [gunzipMembersOkio] (in common, so it is also tested on the JVM). */
actual fun gunzipTolerant(source: BufferedSource): GunzipResult = gunzipMembersOkio(source)
