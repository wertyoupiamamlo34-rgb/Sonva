package com.example.data.pegel

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Saved sound profile storing Pegel [com.example.playback.pegel.SoundState] JSON.
 * Profile names are unique case-insensitively (`COLLATE NOCASE`).
 */
@Entity(
  tableName = "profiles",
  indices = [Index(value = ["name"], unique = true)],
)
data class ProfileEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
  val stateJson: String,
  val updatedAt: Long,
)

/**
 * User-created custom EQ preset storing a 10-band gain array as JSON.
 * Preset names are unique case-insensitively (`COLLATE NOCASE`).
 */
@Entity(
  tableName = "presets",
  indices = [Index(value = ["name"], unique = true)],
)
data class PresetEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
  val gainsJson: String,
)

/**
 * Known output device and its bound profile. Deleting the bound profile sets `profileId` to `NULL`
 * (`ForeignKey.SET_NULL`) rather than deleting the remembered device entry.
 */
@Entity(
  tableName = "devices",
  foreignKeys = [
    ForeignKey(
      entity = ProfileEntity::class,
      parentColumns = ["id"],
      childColumns = ["profileId"],
      onDelete = ForeignKey.SET_NULL,
    )
  ],
  indices = [Index("profileId")],
)
data class DeviceEntity(
  @PrimaryKey val key: String,
  val label: String,
  val profileId: Long?,
  val lastSeen: Long,
  val type: String? = null,
  val suggestion: String? = null,
)

@Dao
interface ProfileDao {
  @Query("SELECT * FROM profiles ORDER BY name COLLATE NOCASE")
  fun observeAll(): Flow<List<ProfileEntity>>

  @Query("SELECT * FROM profiles ORDER BY name COLLATE NOCASE")
  suspend fun all(): List<ProfileEntity>

  @Query("SELECT * FROM profiles WHERE id = :id")
  suspend fun byId(id: Long): ProfileEntity?

  @Query("SELECT * FROM profiles WHERE name = :name COLLATE NOCASE")
  suspend fun byName(name: String): ProfileEntity?

  @Insert
  suspend fun insert(profile: ProfileEntity): Long

  @Query("UPDATE profiles SET stateJson = :stateJson, updatedAt = :now WHERE id = :id")
  suspend fun setState(id: Long, stateJson: String, now: Long)

  @Query("UPDATE profiles SET name = :name, updatedAt = :now WHERE id = :id")
  suspend fun setName(id: Long, name: String, now: Long)

  @Query("DELETE FROM profiles WHERE id = :id")
  suspend fun delete(id: Long)

  @Query("DELETE FROM profiles")
  suspend fun clear()
}

@Dao
interface PresetDao {
  @Query("SELECT * FROM presets ORDER BY name COLLATE NOCASE")
  fun observeAll(): Flow<List<PresetEntity>>

  @Query("SELECT * FROM presets ORDER BY name COLLATE NOCASE")
  suspend fun all(): List<PresetEntity>

  @Query("SELECT * FROM presets WHERE id = :id")
  suspend fun byId(id: Long): PresetEntity?

  @Query("SELECT * FROM presets WHERE name = :name COLLATE NOCASE")
  suspend fun byName(name: String): PresetEntity?

  @Insert
  suspend fun insert(preset: PresetEntity): Long

  @Query("DELETE FROM presets WHERE id = :id")
  suspend fun delete(id: Long)

  @Query("DELETE FROM presets")
  suspend fun clear()
}

@Dao
interface DeviceDao {
  @Query("SELECT * FROM devices ORDER BY label COLLATE NOCASE")
  fun observeAll(): Flow<List<DeviceEntity>>

  @Query("SELECT * FROM devices ORDER BY label COLLATE NOCASE")
  suspend fun all(): List<DeviceEntity>

  @Query("SELECT * FROM devices WHERE `key` = :key")
  suspend fun byKey(key: String): DeviceEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(device: DeviceEntity)

  @Query("DELETE FROM devices WHERE `key` = :key")
  suspend fun delete(key: String)

  @Query("DELETE FROM devices")
  suspend fun clear()
}

@Database(
  entities = [ProfileEntity::class, PresetEntity::class, DeviceEntity::class],
  version = 1,
  exportSchema = false,
)
abstract class SonvaPegelDatabase : RoomDatabase() {
  abstract fun profiles(): ProfileDao
  abstract fun presets(): PresetDao
  abstract fun devices(): DeviceDao

  companion object {
    const val DB_NAME = "sonva_pegel.db"

    @Volatile
    private var INSTANCE: SonvaPegelDatabase? = null

    private val FOREIGN_KEY_CALLBACK = object : Callback() {
      override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        db.setForeignKeyConstraintsEnabled(true)
      }
    }

    val MIGRATIONS: Array<Migration> = emptyArray()

    fun getInstance(context: Context): SonvaPegelDatabase {
      return INSTANCE ?: synchronized(this) {
        INSTANCE ?: Room.databaseBuilder(
          context.applicationContext,
          SonvaPegelDatabase::class.java,
          DB_NAME,
        )
          .addCallback(FOREIGN_KEY_CALLBACK)
          .addMigrations(*MIGRATIONS)
          .build()
          .also { INSTANCE = it }
      }
    }

    internal fun inMemory(context: Context): SonvaPegelDatabase =
      Room.inMemoryDatabaseBuilder(
        context.applicationContext,
        SonvaPegelDatabase::class.java,
      )
        .allowMainThreadQueries()
        .addCallback(FOREIGN_KEY_CALLBACK)
        .build()
  }
}
