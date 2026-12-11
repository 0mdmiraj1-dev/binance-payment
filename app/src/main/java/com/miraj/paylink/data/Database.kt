package com.miraj.paylink.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** Kinds of rows kept in local history. */
object TxType {
    const val PAY = "PAY"            // Paid from this app (QR / link)
    const val REQUEST = "REQUEST"    // Payment request created in this app
    const val RECEIVED = "RECEIVED"  // Incoming payment synced from Binance Pay history
    const val SENT = "SENT"          // Outgoing payment synced from Binance Pay history
}

object TxStatus {
    const val PROCESSING = "PROCESSING"
    const val SUCCESS = "SUCCESS"
    const val FAILED = "FAILED"
    const val CREATED = "CREATED"    // Request link generated
}

@Entity(
    tableName = "transactions",
    indices = [Index(value = ["externalId"], unique = true)]
)
data class TxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** payOrderId, Binance Pay transactionId, or request link; used to avoid duplicates. */
    val externalId: String? = null,
    val type: String,
    val status: String,
    val amount: Double,
    val currency: String,
    /** Value in USD at the time of the transaction, used for limits. */
    val usdAmount: Double,
    /** Payee / payer nickname. Comes from Binance and is shown as plain text only. */
    val counterparty: String? = null,
    val note: String? = null,
    val link: String? = null,
    val errorMessage: String? = null,
    /** Binance Pay bizType, needed to look up a pending payment's status later. */
    val bizType: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface TxDao {
    @Query("SELECT * FROM transactions ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TxEntity>>

    @Insert
    suspend fun insert(tx: TxEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(txs: List<TxEntity>): List<Long>

    @Update
    suspend fun update(tx: TxEntity)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TxEntity?

    @Query("SELECT * FROM transactions WHERE type = :type AND status = :status")
    suspend fun byTypeAndStatus(type: String, status: String): List<TxEntity>

    @Query("SELECT COUNT(*) FROM transactions WHERE externalId = :externalId")
    suspend fun countByExternalId(externalId: String): Int

    /** USD total of rows of [types] in [statuses] created at or after [since]. */
    @Query(
        "SELECT COALESCE(SUM(usdAmount), 0) FROM transactions " +
            "WHERE type IN (:types) AND status IN (:statuses) AND createdAt >= :since"
    )
    fun observeUsdSince(types: List<String>, statuses: List<String>, since: Long): Flow<Double>

    @Query(
        "SELECT COALESCE(SUM(usdAmount), 0) FROM transactions " +
            "WHERE type IN (:types) AND status IN (:statuses) AND createdAt >= :since"
    )
    suspend fun usdSince(types: List<String>, statuses: List<String>, since: Long): Double

    /** Deletes rows older than [before]. Today's rows stay so daily limits can't be reset. */
    @Query("DELETE FROM transactions WHERE createdAt < :before")
    suspend fun clearBefore(before: Long)
}

@Database(entities = [TxEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun txDao(): TxDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN bizType TEXT")
            }
        }

        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "paylink.db"
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
    }
}
