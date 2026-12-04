package com.zikr.ring.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Prayer status, chosen by tap. */
enum class PrayerStatus(val label: String) { None("Not prayed"), Alone("Alone"), Jamaat("Jamaat"), Mosque("Mosque") }

val PRAYERS = listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")

/** One day of the worship checklist. Statuses are PrayerStatus ordinals. */
@Entity(tableName = "prayer_day")
data class PrayerDay(
    @PrimaryKey val day: String,
    val fajr: Int = 0,
    val dhuhr: Int = 0,
    val asr: Int = 0,
    val maghrib: Int = 0,
    val isha: Int = 0,
    val quran: Boolean = false,
    val quranPages: Int? = null,
    val quranMinutes: Int? = null,
) {
    fun statuses(): List<PrayerStatus> = listOf(fajr, dhuhr, asr, maghrib, isha).map { PrayerStatus.entries.getOrElse(it) { PrayerStatus.None } }

    fun with(index: Int, s: PrayerStatus): PrayerDay = when (index) {
        0 -> copy(fajr = s.ordinal); 1 -> copy(dhuhr = s.ordinal); 2 -> copy(asr = s.ordinal)
        3 -> copy(maghrib = s.ordinal); else -> copy(isha = s.ordinal)
    }

    val prayedCount get() = statuses().count { it != PrayerStatus.None }
}

@Entity(tableName = "todo_item")
data class TodoItem(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val position: Int)

/** A row exists only while the item is ticked for that day. */
@Entity(tableName = "todo_check", primaryKeys = ["day", "itemId"])
data class TodoCheck(val day: String, val itemId: Long)

/**
 * A saved dua (from a mahfil, a book, ...).
 * schedule: 0 = just saved, 1 = every day, 2 = weekly on [days] (bit 0 = Monday … bit 6 = Sunday).
 * Scheduled duas appear in the Today checklist on their days.
 */
@Entity(tableName = "dua")
data class Dua(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val text: String = "",
    val source: String = "",
    val note: String = "",
    val schedule: Int = 0,
    val days: Int = 0,
    val created: Long = System.currentTimeMillis(),
)

@Entity(tableName = "dua_check", primaryKeys = ["day", "duaId"])
data class DuaCheck(val day: String, val duaId: Long)

/** Snapshot of a zikr's total for a day (kept up to date during the day, final after midnight). */
@Entity(tableName = "zikr_day", primaryKeys = ["day", "zikrId"])
data class ZikrDay(val day: String, val zikrId: Long, val name: String, val done: Int, val target: Int)

/**
 * Qaza debt ledger. Total debt of a zikr = SUM(amount).
 * kind: shortfall (+, one row per day), extra (−, extra ring counts), payment (−, manual or pay mode),
 * edit (±, set to a number), forgive (−), added (+, "Add debt" for a chosen day).
 * A dated row the user deletes keeps amount 0, so the day is never closed again.
 */
@Entity(tableName = "debt")
data class DebtRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val zikrId: Long,
    val zikrName: String,
    val day: String,
    val amount: Int,
    val kind: String,
    val time: Long = System.currentTimeMillis(),
    val note: String? = null,
)

data class ZikrDebt(val zikrId: Long, val total: Int)

@Dao
interface WorshipDao {
    // prayers / quran
    @Query("SELECT * FROM prayer_day WHERE day = :day") fun prayerFlow(day: String): Flow<PrayerDay?>
    @Query("SELECT * FROM prayer_day WHERE day = :day") suspend fun prayer(day: String): PrayerDay?
    @Query("SELECT * FROM prayer_day ORDER BY day") fun allPrayersFlow(): Flow<List<PrayerDay>>
    @Query("SELECT * FROM prayer_day ORDER BY day") suspend fun allPrayers(): List<PrayerDay>
    @Upsert suspend fun savePrayer(p: PrayerDay)

    // to-do
    @Query("SELECT * FROM todo_item ORDER BY position, id") fun todosFlow(): Flow<List<TodoItem>>
    @Query("SELECT * FROM todo_item ORDER BY position, id") suspend fun todos(): List<TodoItem>
    @Insert suspend fun insertTodo(t: TodoItem): Long
    @Update suspend fun updateTodos(vararg t: TodoItem)
    @Query("DELETE FROM todo_item WHERE id = :id") suspend fun deleteTodo(id: Long)
    @Query("SELECT * FROM todo_check WHERE day = :day") fun todoChecksFlow(day: String): Flow<List<TodoCheck>>
    @Query("SELECT * FROM todo_check WHERE day = :day") suspend fun todoChecks(day: String): List<TodoCheck>
    @Query("SELECT * FROM todo_check") suspend fun allTodoChecks(): List<TodoCheck>
    @Query("SELECT * FROM todo_check") fun allTodoChecksFlow(): Flow<List<TodoCheck>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun check(c: TodoCheck)
    @Delete suspend fun uncheck(c: TodoCheck)

    // duas
    @Query("SELECT * FROM dua ORDER BY created DESC") fun duasFlow(): Flow<List<Dua>>
    @Query("SELECT * FROM dua ORDER BY created DESC") suspend fun duas(): List<Dua>
    @Insert suspend fun insertDua(d: Dua): Long
    @Update suspend fun updateDua(d: Dua)
    @Query("DELETE FROM dua WHERE id = :id") suspend fun deleteDua(id: Long)
    @Query("SELECT * FROM dua_check WHERE day = :day") fun duaChecksFlow(day: String): Flow<List<DuaCheck>>
    @Query("SELECT * FROM dua_check WHERE day = :day") suspend fun duaChecks(day: String): List<DuaCheck>
    @Query("SELECT * FROM dua_check") suspend fun allDuaChecks(): List<DuaCheck>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun checkDua(c: DuaCheck)
    @Delete suspend fun uncheckDua(c: DuaCheck)

    // zikr daily totals
    @Upsert suspend fun saveZikrDays(rows: List<ZikrDay>)
    @Query("SELECT * FROM zikr_day WHERE day = :day") suspend fun zikrDays(day: String): List<ZikrDay>
    @Query("SELECT * FROM zikr_day ORDER BY day") fun allZikrDaysFlow(): Flow<List<ZikrDay>>
    @Query("SELECT * FROM zikr_day ORDER BY day") suspend fun allZikrDays(): List<ZikrDay>

    // debt
    @Insert suspend fun insertDebt(rows: List<DebtRow>)
    @Query("SELECT * FROM debt ORDER BY day, id") fun debtFlow(): Flow<List<DebtRow>>
    @Query("SELECT * FROM debt ORDER BY day, id") suspend fun debts(): List<DebtRow>
    @Query("SELECT * FROM debt WHERE zikrId = :zikrId ORDER BY day, id") suspend fun debtsOf(zikrId: Long): List<DebtRow>
    @Query("UPDATE debt SET amount = :amount, note = :note WHERE id = :id") suspend fun setDebtAmount(id: Long, amount: Int, note: String?)
}
