package app.nonnawatch.listener.light

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

/*
 * The listener's local database (Room, the form's "Local DB" item). It holds only light changes
 * that have not reached the hub yet; audio is never saved (docs/api-contract.md). It lives in the
 * app's private storage, and allowBackup="false" keeps it off Google's backups.
 *
 * Room checks every query below against the table while the app builds, so a typo in the SQL is a
 * build error, not a crash on the phone.
 */

/** One light change waiting for the hub, as a row. [room] is a Room id, [state] the wire name. */
@Entity(tableName = "waiting_lights")
data class WaitingLightRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val room: String,
    val tsMs: Long,
    val state: String,
    val lux: Float,
)

/**
 * The queries [LightBuffer] needs. An interface, so the unit tests can stand in a plain list for
 * the database; Room writes the real one.
 */
@Dao
interface WaitingLightDao {
    @Insert
    suspend fun insert(row: WaitingLightRow): Long

    /** The oldest first; [limit] at most. */
    @Query("SELECT * FROM waiting_lights WHERE room = :room ORDER BY tsMs, id LIMIT :limit")
    suspend fun oldest(room: String, limit: Int): List<WaitingLightRow>

    @Query("DELETE FROM waiting_lights WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    /** Rows from another room, or from before [oldestMs], can no longer be sent. */
    @Query("DELETE FROM waiting_lights WHERE room != :room OR tsMs < :oldestMs")
    suspend fun deleteStale(room: String, oldestMs: Long)

    /** Deletes all but the newest [keep] rows. */
    @Query(
        "DELETE FROM waiting_lights WHERE id NOT IN " +
            "(SELECT id FROM waiting_lights ORDER BY tsMs DESC, id DESC LIMIT :keep)",
    )
    suspend fun keepNewest(keep: Int)

    @Query("SELECT COUNT(*) FROM waiting_lights WHERE room = :room")
    suspend fun count(room: String): Int
}

@Database(entities = [WaitingLightRow::class], version = 1, exportSchema = false)
abstract class ListenerDatabase : RoomDatabase() {
    abstract fun waitingLights(): WaitingLightDao

    companion object {
        @Volatile
        private var instance: ListenerDatabase? = null

        /** One database for the app's process: opening it twice would give two connections. */
        fun get(context: Context): ListenerDatabase = instance ?: synchronized(this) {
            instance ?: androidx.room.Room.databaseBuilder(
                context.applicationContext,
                ListenerDatabase::class.java,
                "listener.db",
            ).build().also { instance = it }
        }
    }
}
