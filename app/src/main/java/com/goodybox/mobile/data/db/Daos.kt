package com.goodybox.mobile.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** 日期桶聚合计数（月历圆点用）：白=等待、绿=完成口径在 UI 层换算 */
data class DateCount(val date: String, val cnt: Int, val doneCnt: Int)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE date = :date ORDER BY time ASC, rowid ASC")
    fun observeOnDate(date: String): Flow<List<TaskEntity>>

    @Query(
        "SELECT date, COUNT(*) AS cnt, CAST(SUM(CASE WHEN done THEN 1 ELSE 0 END) AS INTEGER) AS doneCnt " +
            "FROM tasks WHERE date BETWEEN :start AND :end GROUP BY date"
    )
    fun observeCounts(start: String, end: String): Flow<List<DateCount>>

    /** 同上的一次性查询（小组件刷新用） */
    @Query(
        "SELECT date, COUNT(*) AS cnt, CAST(SUM(CASE WHEN done THEN 1 ELSE 0 END) AS INTEGER) AS doneCnt " +
            "FROM tasks WHERE date BETWEEN :start AND :end GROUP BY date"
    )
    suspend fun countsBetween(start: String, end: String): List<DateCount>

    @Query("SELECT * FROM tasks")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks")
    suspend fun all(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE uuid = :uuid")
    suspend fun byUuid(uuid: String): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE uuid = :uuid")
    suspend fun delete(uuid: String)

    @Query("DELETE FROM tasks")
    suspend fun deleteAll()

    @Query("UPDATE tasks SET notified = 1 WHERE uuid = :uuid")
    suspend fun markNotified(uuid: String)
}

@Dao
interface MirrorDao {
    @Query("SELECT * FROM mirror")
    suspend fun all(): List<MirrorEntity>

    @Query("SELECT * FROM mirror WHERE uuid = :uuid")
    suspend fun byUuid(uuid: String): MirrorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MirrorEntity)

    @Query("DELETE FROM mirror WHERE uuid = :uuid")
    suspend fun delete(uuid: String)

    @Query("DELETE FROM mirror")
    suspend fun deleteAll()
}

@Dao
interface PendingDao {
    @Query("SELECT * FROM pending")
    suspend fun all(): List<PendingEntity>

    @Query("SELECT * FROM pending WHERE uuid = :uuid")
    suspend fun byUuid(uuid: String): PendingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingEntity)

    @Query("DELETE FROM pending WHERE uuid = :uuid")
    suspend fun delete(uuid: String)

    @Query("DELETE FROM pending")
    suspend fun deleteAll()
}
