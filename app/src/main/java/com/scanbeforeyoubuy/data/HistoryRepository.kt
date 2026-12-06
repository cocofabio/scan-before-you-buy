package com.scanbeforeyoubuy.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.scanbeforeyoubuy.domain.LenientJson
import com.scanbeforeyoubuy.domain.RiskReport
import com.scanbeforeyoubuy.domain.Verdict
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

@Entity(tableName = "scans")
internal data class ScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mint: String,
    val title: String,
    val verdict: String,
    val scannedAtEpochMs: Long,
    val walletAddress: String?,
    val reportJson: String,
)

internal data class SavedScan(
    val report: RiskReport,
    val walletAddress: String?,
)

internal data class ScanSummary(
    val id: Long,
    val mint: String,
    val title: String,
    val verdict: Verdict,
    val scannedAtEpochMs: Long,
)

@Dao
internal interface ScanDao {
    @Query("SELECT * FROM scans ORDER BY scannedAtEpochMs DESC LIMIT 50")
    fun observeRecent(): Flow<List<ScanEntity>>

    @Insert
    suspend fun insert(entity: ScanEntity): Long

    @Query("SELECT * FROM scans WHERE id = :id")
    suspend fun get(id: Long): ScanEntity?

    @Query("DELETE FROM scans")
    suspend fun clear()

    @Query(
        "DELETE FROM scans WHERE id NOT IN (SELECT id FROM scans ORDER BY scannedAtEpochMs DESC LIMIT 100)",
    )
    suspend fun trim()
}

@Database(entities = [ScanEntity::class], version = 1, exportSchema = false)
internal abstract class ScanDatabase : RoomDatabase() {
    abstract fun scans(): ScanDao
}

internal fun openScanDatabase(context: Context): ScanDatabase {
    return Room.databaseBuilder(
        context.applicationContext,
        ScanDatabase::class.java,
        "scans.db",
    ).build()
}

internal class HistoryRepository(private val dao: ScanDao) {
    fun observe(): Flow<List<ScanSummary>> = dao.observeRecent().map { rows ->
        rows.mapNotNull { it.toSummary() }
    }

    suspend fun save(report: RiskReport, walletAddress: String?): Long {
        val id = dao.insert(
            ScanEntity(
                mint = report.mintAddress,
                title = report.market?.symbol?.takeIf { it.isNotBlank() } ?: report.mintAddress,
                verdict = report.verdict.name,
                scannedAtEpochMs = report.scannedAtEpochMs,
                walletAddress = walletAddress,
                reportJson = LenientJson.encodeToString(report),
            ),
        )
        dao.trim()
        return id
    }

    suspend fun get(id: Long): SavedScan? {
        val row = dao.get(id) ?: return null
        val report = runCatching { LenientJson.decodeFromString<RiskReport>(row.reportJson) }.getOrNull()
            ?: return null
        return SavedScan(report = report, walletAddress = row.walletAddress)
    }

    suspend fun clear() {
        dao.clear()
    }

    private fun ScanEntity.toSummary(): ScanSummary? {
        val parsed = runCatching { Verdict.valueOf(verdict) }.getOrNull() ?: return null
        return ScanSummary(
            id = id,
            mint = mint,
            title = title,
            verdict = parsed,
            scannedAtEpochMs = scannedAtEpochMs,
        )
    }
}
