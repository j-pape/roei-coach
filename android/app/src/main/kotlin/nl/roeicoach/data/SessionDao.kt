package nl.roeicoach.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class SessionDao {
    @Insert abstract suspend fun insertSession(s: SessionEntity): Long
    @Insert abstract suspend fun insertStrokes(list: List<StrokeEntity>)

    /** Bewaart een sessie met al haar halen in één transactie; geeft het id terug. */
    @Transaction
    open suspend fun saveSession(s: SessionEntity, strokes: List<StrokeEntity>): Long {
        val id = insertSession(s)
        insertStrokes(strokes.map { it.copy(sessionId = id) })
        return id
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

    /** Bewaart een ploegsessie (de slag als sessie) met haar halen en alle plaatsen in één transactie. */
    @Transaction
    open suspend fun saveCrewSession(s: SessionEntity, strokes: List<StrokeEntity>, seats: List<SeatEntity>): Long {
        val id = saveSession(s, strokes)
        insertSeats(seats.map { it.copy(sessionId = id) })
        return id
    }

    @Query("UPDATE seats SET oarSide = :side WHERE sessionId = :id AND seat = :seat") abstract suspend fun setSeatOar(id: Long, seat: Int, side: String)
    @Query("SELECT id FROM sessions") abstract suspend fun allIds(): List<Long>

    @Query("SELECT COUNT(*) FROM sessions") abstract suspend fun count(): Int
}
