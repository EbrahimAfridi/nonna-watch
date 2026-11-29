package app.nonnawatch.family.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/*
 * The family app's local database (Room, the form's "Local DB" item): this phone's copy of today's
 * timeline of each home, so the Today tab also shows without internet (A9). It holds only what
 * Firestore already showed this person: sound names, rooms and times, never audio or words. It is
 * in the app's private storage, allowBackup="false" keeps it off Google's backups, and signing out
 * deletes it.
 *
 * Room checks every query below against the tables while the app builds, so a typo in the SQL is
 * a build error, not a crash on the phone.
 */

/** One event of today, as Firestore gave it, for [homeId]. */
@Entity(tableName = "cached_events", primaryKeys = ["homeId", "id"])
data class CachedEventRow(
    val homeId: String,
    val id: String,
    val room: String,
    val sound: String,
    val category: String,
    val startMs: Long,
    val endMs: Long,
)

/** Which day the copy of [homeId] is, and when it last came from Firestore's server. */
@Entity(tableName = "cached_days")
data class CachedDayRow(
    @PrimaryKey val homeId: String,
    /** The home's midnight at the start of that day. */
    val dayStartMs: Long,
    val savedAtMs: Long,
)

/**
 * The queries [TodayTimeline] needs. An abstract class rather than an interface, so the two
 * changes that belong together each run as one transaction; the unit tests stand a list in for
 * the database.
 */
@Dao
abstract class TimelineDao {
    /** The oldest first, as Firestore gives them; a new list each time the table changes. */
    @Query("SELECT * FROM cached_events WHERE homeId = :homeId AND startMs >= :sinceMs ORDER BY startMs, id")
    abstract fun events(homeId: String, sinceMs: Long): Flow<List<CachedEventRow>>

    @Query("SELECT * FROM cached_days WHERE homeId = :homeId")
    abstract fun day(homeId: String): Flow<CachedDayRow?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveDay(day: CachedDayRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertEvents(rows: List<CachedEventRow>)

    @Query("DELETE FROM cached_events WHERE homeId = :homeId")
    abstract suspend fun deleteEvents(homeId: String)

    @Query("DELETE FROM cached_events")
    abstract suspend fun deleteAllEvents()

    @Query("DELETE FROM cached_days")
    abstract suspend fun deleteAllDays()

    /**
     * The copy of one home becomes exactly [rows]: an event deleted in Firestore goes, and so
     * does yesterday.
     */
    @Transaction
    open suspend fun replaceDay(day: CachedDayRow, rows: List<CachedEventRow>) {
        deleteEvents(day.homeId)
        insertEvents(rows)
        saveDay(day)
    }

    /** Deletes every home's copy: at sign-out, so the next person on this phone sees none. */
    @Transaction
    open suspend fun clear() {
        deleteAllEvents()
        deleteAllDays()
    }
}

internal fun cachedRow(homeId: String, event: TimelineEvent) = CachedEventRow(
    homeId = homeId,
    id = event.id,
    room = event.room,
    sound = event.sound,
    category = event.category,
    startMs = event.startMs,
    endMs = event.endMs,
)

internal fun CachedEventRow.toEvent() = TimelineEvent(id, room, sound, category, startMs, endMs)

@Database(entities = [CachedEventRow::class, CachedDayRow::class], version = 1, exportSchema = false)
abstract class FamilyDatabase : RoomDatabase() {
    abstract fun timeline(): TimelineDao

    companion object {
        @Volatile
        private var instance: FamilyDatabase? = null

        /** One database for the app's process: opening it twice would give two connections. */
        fun get(context: Context): FamilyDatabase = instance ?: synchronized(this) {
            instance ?: androidx.room.Room.databaseBuilder(
                context.applicationContext,
                FamilyDatabase::class.java,
                "family.db",
            ).build().also { instance = it }
        }
    }
}
