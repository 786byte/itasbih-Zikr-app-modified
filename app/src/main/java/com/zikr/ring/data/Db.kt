package com.zikr.ring.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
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
    @ColumnInfo(defaultValue = "-1") val writtenCount: Int = -1,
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

@Database(entities = [Zikr::class, DayStateRow::class, CountLog::class], version = 2, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): ZikrDao

    companion object {
        fun create(ctx: Context): AppDb =
            Room.databaseBuilder(ctx, AppDb::class.java, "zikr.db").addMigrations(MIGRATION_1_2).build()

        /** v0.2: remember the count we wrote with 0x39 until a tap confirms it. Keeps plan and history. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE day_state ADD COLUMN writtenCount INTEGER NOT NULL DEFAULT -1")
            }
        }

        val DEFAULT_PLAN = listOf(
            "Astaghfirullah Lazim" to 1000,
            "Sallallahu Alaihi Wasallam" to 1000,
            "Alhamdulillah Ya Hamid" to 1000,
        )
    }
}
