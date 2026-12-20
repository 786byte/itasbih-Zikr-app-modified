package com.zikr.ring.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "zikr")
data class Zikr(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val target: Int,
    val position: Int,
    /** The zikr in Arabic script (optional; empty = taken from the built-in list when the name is known). */
    @ColumnInfo(defaultValue = "") val arabic: String = "",
)

/** Single row (id = 0) holding today's progress. */
@Entity(tableName = "day_state")
data class DayStateRow(
    @PrimaryKey val id: Int = 0,
    val date: String,
    val counts: String,
    val extra: Int,
    val lastRingCount: Int,
    val needRingWrite: Boolean,
    val ringZikrId: Long,
    val ringTarget: Int,
    /** v0.2 field, no longer used (the ring never takes a 0x39 count). Kept so old backups and the schema stay valid. */
    @ColumnInfo(defaultValue = "-1") val writtenCount: Int = -1,
    /** When lastRingCount was saved (epoch ms). */
    @ColumnInfo(defaultValue = "0") val lastRingTime: Long = 0,
    /** Zikr ids that already got today's target vibration, comma separated. */
    @ColumnInfo(defaultValue = "") val vibrated: String = "",
    /** The active zikr when lastRingCount was saved. */
    @ColumnInfo(defaultValue = "-1") val lastRingZikr: Long = -1,
    /** The ring's own timestamp (0x33) of that reading, epoch seconds; 0 = unknown. */
    @ColumnInfo(defaultValue = "0") val lastRingTs: Long = 0,
    /** A lower reading not trusted yet (-1 = none). Never moves lastRingCount by itself. */
    @ColumnInfo(defaultValue = "-1") val pendingLow: Int = -1,
    /** The zikr chosen with Play (-1 = plan order). */
    @ColumnInfo(defaultValue = "-1") val playing: Long = -1,
    /** The last quick add, for Undo ("zikrId:amount,…", x = extra). */
    @ColumnInfo(defaultValue = "") val undo: String = "",
)

/**
 * Local log of every count and event.
 * kind: "count" (amount credited to zikrId; zikrId null = extra), "event" (note only).
 */
@Entity(tableName = "count_log")
data class CountLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val day: String,
    val kind: String,
    val ringCount: Int? = null,
    val zikrId: Long? = null,
    val zikrName: String? = null,
    val amount: Int = 0,
    val note: String? = null,
)

data class DayTotal(val day: String, val zikrName: String?, val total: Int)

@Dao
interface ZikrDao {
    @Query("SELECT * FROM zikr ORDER BY position, id")
    fun planFlow(): Flow<List<Zikr>>

    @Query("SELECT * FROM zikr ORDER BY position, id")
    suspend fun plan(): List<Zikr>

    @Insert suspend fun insert(z: Zikr): Long
    @Update suspend fun update(vararg z: Zikr)
    @Query("DELETE FROM zikr WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE zikr SET position = :position WHERE id = :id") suspend fun setPosition(id: Long, position: Int)

    @Query("SELECT * FROM day_state WHERE id = 0") suspend fun dayState(): DayStateRow?
    @Upsert suspend fun saveDayState(s: DayStateRow)

    @Insert suspend fun log(entries: List<CountLog>)

    @Query("SELECT * FROM count_log ORDER BY id")
    suspend fun allLogs(): List<CountLog>

    @Query(
        "SELECT day, zikrName, SUM(amount) AS total FROM count_log WHERE kind = 'count' " +
            "GROUP BY day, zikrName ORDER BY day DESC, MIN(id)"
    )
    fun dayTotals(): Flow<List<DayTotal>>
}

/** Whole-database access for backup and restore. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM zikr") suspend fun zikr(): List<Zikr>
    @Query("SELECT * FROM count_log ORDER BY id") suspend fun events(): List<CountLog>

    @Query("DELETE FROM zikr") suspend fun clearZikr()
    @Query("DELETE FROM day_state") suspend fun clearDayState()
    @Query("DELETE FROM count_log") suspend fun clearEvents()
    @Query("DELETE FROM prayer_day") suspend fun clearPrayers()
    @Query("DELETE FROM todo_item") suspend fun clearTodos()
    @Query("DELETE FROM todo_check") suspend fun clearTodoChecks()
    @Query("DELETE FROM dua") suspend fun clearDuas()
    @Query("DELETE FROM dua_check") suspend fun clearDuaChecks()
    @Query("DELETE FROM zikr_day") suspend fun clearZikrDays()
    @Query("DELETE FROM debt") suspend fun clearDebts()

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putZikr(l: List<Zikr>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDayState(s: DayStateRow)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putEvents(l: List<CountLog>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPrayers(l: List<PrayerDay>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTodos(l: List<TodoItem>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTodoChecks(l: List<TodoCheck>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDuas(l: List<Dua>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDuaChecks(l: List<DuaCheck>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putZikrDays(l: List<ZikrDay>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDebts(l: List<DebtRow>)
}

@Database(
    entities = [
        Zikr::class, DayStateRow::class, CountLog::class,
        PrayerDay::class, TodoItem::class, TodoCheck::class, Dua::class, DuaCheck::class, ZikrDay::class, DebtRow::class,
    ],
    version = 8, exportSchema = false,
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): ZikrDao
    abstract fun worship(): WorshipDao
    abstract fun backup(): BackupDao

    companion object {
        fun create(ctx: Context): AppDb =
            Room.databaseBuilder(ctx, AppDb::class.java, "zikr.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8).build()

        /** v0.2: remember the count we wrote with 0x39 until a tap confirms it. Keeps plan and history. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE day_state ADD COLUMN writtenCount INTEGER NOT NULL DEFAULT -1")
            }
        }

        /** v0.7: undo of the last quick add. */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE zikr ADD COLUMN arabic TEXT NOT NULL DEFAULT ''")
            }
        }
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE day_state ADD COLUMN undo TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v0.6: the zikr chosen with Play. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE day_state ADD COLUMN playing INTEGER NOT NULL DEFAULT -1")
            }
        }

        /** v0.5: the zikr and the ring's timestamp with lastRingCount, and an untrusted lower reading. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE day_state ADD COLUMN lastRingZikr INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE day_state ADD COLUMN lastRingTs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE day_state ADD COLUMN pendingLow INTEGER NOT NULL DEFAULT -1")
            }
        }

        /** v0.4: when the last ring count was saved, and which zikr already vibrated today. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE day_state ADD COLUMN lastRingTime INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE day_state ADD COLUMN vibrated TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v0.3: worship checklist, to-do, duas, daily zikr totals, debt. Existing data is kept. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "CREATE TABLE IF NOT EXISTS `prayer_day` (`day` TEXT NOT NULL, `fajr` INTEGER NOT NULL, `dhuhr` INTEGER NOT NULL, `asr` INTEGER NOT NULL, `maghrib` INTEGER NOT NULL, `isha` INTEGER NOT NULL, `quran` INTEGER NOT NULL, `quranPages` INTEGER, `quranMinutes` INTEGER, PRIMARY KEY(`day`))",
                    "CREATE TABLE IF NOT EXISTS `todo_item` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `position` INTEGER NOT NULL)",
                    "CREATE TABLE IF NOT EXISTS `todo_check` (`day` TEXT NOT NULL, `itemId` INTEGER NOT NULL, PRIMARY KEY(`day`, `itemId`))",
                    "CREATE TABLE IF NOT EXISTS `dua` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `text` TEXT NOT NULL, `source` TEXT NOT NULL, `note` TEXT NOT NULL, `schedule` INTEGER NOT NULL, `days` INTEGER NOT NULL, `created` INTEGER NOT NULL)",
                    "CREATE TABLE IF NOT EXISTS `dua_check` (`day` TEXT NOT NULL, `duaId` INTEGER NOT NULL, PRIMARY KEY(`day`, `duaId`))",
                    "CREATE TABLE IF NOT EXISTS `zikr_day` (`day` TEXT NOT NULL, `zikrId` INTEGER NOT NULL, `name` TEXT NOT NULL, `done` INTEGER NOT NULL, `target` INTEGER NOT NULL, PRIMARY KEY(`day`, `zikrId`))",
                    "CREATE TABLE IF NOT EXISTS `debt` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `zikrId` INTEGER NOT NULL, `zikrName` TEXT NOT NULL, `day` TEXT NOT NULL, `amount` INTEGER NOT NULL, `kind` TEXT NOT NULL, `time` INTEGER NOT NULL, `note` TEXT)",
                ).forEach(db::execSQL)
            }
        }

        val DEFAULT_PLAN = listOf(
            "Astaghfirullah Lazim" to 1000,
            "Sallallahu Alaihi Wasallam" to 1000,
            "Alhamdulillah Ya Hamid" to 1000,
        )

        /** Examples, added once. The user can rename or delete them. */
        val DEFAULT_TODOS = listOf("Sunnah / Nafl", "Tahajjud", "Morning azkar", "Evening azkar", "Dua before sleep")
    }
}
