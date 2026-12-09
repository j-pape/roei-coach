package nl.roeicoach.data

import okio.Path

actual fun openTestDatabase(dir: Path): AppDatabase = openAppDatabase(dir / AppDatabase.NAME)
