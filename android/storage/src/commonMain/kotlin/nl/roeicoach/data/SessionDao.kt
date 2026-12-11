package nl.roeicoach.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
abstract class SessionDao {
    @Insert abstract suspend fun insertSession(s: SessionEntity): Long
    @Insert abstract suspend fun insertStrokes(list: List<StrokeEntity>)

    /** Stores a session with all its strokes in one transaction; returns the id. */
    @Transaction
    open suspend fun saveSession(s: SessionEntity, strokes: List<StrokeEntity>): Long {
        val id = insertSession(s)
        insertStrokes(strokes.map { it.copy(sessionId = id) })
        return id
    }

    @Update abstract suspend fun updateSession(s: SessionEntity)
    @Query("DELETE FROM strokes WHERE sessionId = :id") abstract suspend fun deleteStrokes(id: Long)

    /** Replaces the summary and the strokes of an existing session (the analysis of a live recording afterwards) in one transaction; id, name, erg data and creator stay. */
    @Transaction
    open suspend fun replaceAnalysis(s: SessionEntity, strokes: List<StrokeEntity>) {
        updateSession(s)
        deleteStrokes(s.id)
        insertStrokes(strokes.map { it.copy(sessionId = s.id) })
    }

    @Query("SELECT * FROM sessions ORDER BY createdAt DESC") abstract fun observeSessions(): Flow<List<SessionEntity>>
    @Query("SELECT * FROM sessions ORDER BY createdAt DESC") abstract suspend fun sessions(): List<SessionEntity>
    @Query("SELECT * FROM sessions WHERE id = :id") abstract suspend fun session(id: Long): SessionEntity?
    @Query("SELECT * FROM strokes WHERE sessionId = :id ORDER BY idx") abstract suspend fun strokes(id: Long): List<StrokeEntity>
    @Query("UPDATE sessions SET name = :name WHERE id = :id") abstract suspend fun rename(id: Long, name: String?)
    @Query("UPDATE sessions SET riderHeightCm = :cm WHERE id = :id") abstract suspend fun setRiderHeight(id: Long, cm: Int?)
    @Query("UPDATE sessions SET selectionJson = :sel, kpiMeanJson = :mean, kpiSpreadJson = :spread, odiagramJson = :od WHERE id = :id")
    abstract suspend fun setSelection(id: Long, sel: String?, mean: String?, spread: String?, od: String?)
    @Query("DELETE FROM sessions WHERE id = :id") abstract suspend fun delete(id: Long)
    @Insert abstract suspend fun insertSeats(list: List<SeatEntity>)
    @Query("SELECT * FROM seats WHERE sessionId = :id ORDER BY seat") abstract suspend fun seats(id: Long): List<SeatEntity>

    /** Stores a crew session (the stroke seat as session) with its strokes and all seats in one transaction. */
    @Transaction
    open suspend fun saveCrewSession(s: SessionEntity, strokes: List<StrokeEntity>, seats: List<SeatEntity>): Long {
        val id = saveSession(s, strokes)
        insertSeats(seats.map { it.copy(sessionId = id) })
        return id
    }

    @Query("UPDATE seats SET oarSide = :side WHERE sessionId = :id AND seat = :seat") abstract suspend fun setSeatOar(id: Long, seat: Int, side: String)
    @Query("SELECT id FROM sessions") abstract suspend fun allIds(): List<Long>

    // ---- ergometer (schema 6) ----
    @Insert abstract suspend fun insertErgStrokes(list: List<ErgStrokeEntity>)
    @Query("SELECT * FROM erg_strokes WHERE sessionId = :id ORDER BY idx") abstract suspend fun ergStrokes(id: Long): List<ErgStrokeEntity>
    @Query("DELETE FROM erg_strokes WHERE sessionId = :id") abstract suspend fun deleteErgStrokes(id: Long)
    @Query("UPDATE sessions SET ergKind = :kind, ergName = :name, ergFirmware = :fw, ergSyncMode = :mode, ergSyncJson = :json, ergFile = :file, ergAnalysisVersion = :version WHERE id = :id")
    abstract suspend fun setErg(id: Long, kind: String?, name: String?, fw: String?, mode: String?, json: String?, file: String?, version: Int)
    @Query("UPDATE sessions SET ergManualMs = :ms WHERE id = :id") abstract suspend fun setErgManual(id: Long, ms: Double)

    /** Replaces the erg rows and the computed synchronisation of a session in one transaction. */
    @Transaction
    open suspend fun replaceErg(id: Long, rows: List<ErgStrokeEntity>, mode: String?, json: String?, version: Int, kind: String?, name: String?, fw: String?, file: String?) {
        deleteErgStrokes(id)
        insertErgStrokes(rows.map { it.copy(sessionId = id) })
        setErg(id, kind, name, fw, mode, json, file, version)
    }

    @Query("SELECT COUNT(*) FROM sessions") abstract suspend fun count(): Int
}
