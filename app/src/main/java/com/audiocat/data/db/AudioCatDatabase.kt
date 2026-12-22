package com.audiocat.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

class FolderModeConverter {
    @TypeConverter fun toInt(mode: FolderMode): Int = mode.ordinal
    @TypeConverter fun fromInt(value: Int): FolderMode = FolderMode.entries[value]
}

@Dao
interface ScanFolderDao {

    @Query("SELECT * FROM scan_folders ORDER BY mode ASC, path COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ScanFolder>>

    @Query("SELECT * FROM scan_folders WHERE mode = :mode")
    suspend fun byMode(mode: FolderMode): List<ScanFolder>

    @Query("SELECT COUNT(*) FROM scan_folders")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(folder: ScanFolder): Long

    @Query("UPDATE scan_folders SET file_count = :count WHERE path = :path")
    suspend fun updateFileCount(path: String, count: Int)

    @Query("DELETE FROM scan_folders WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM scan_folders WHERE path = :path")
    suspend fun deleteByPath(path: String)
}

@Database(
    entities = [Track::class, Playlist::class, PlaylistTrack::class, ScanFolder::class],
    // Bumped whenever the schema changes. The destructive fallback only applies
    // to schemas the app never shipped; the one migration that a shipped build
    // can meet is registered explicitly below, so playlists and the unlisted
    // flags survive an upgrade.
    version = 6,
    exportSchema = true,
)
@TypeConverters(FolderModeConverter::class)
abstract class AudioCatDatabase : RoomDatabase() {

    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun playlistTrackDao(): PlaylistTrackDao
    abstract fun scanFolderDao(): ScanFolderDao

    companion object {
        private const val NAME = "audiocat.db"

        /** The schema version this build expects. */
        private const val SCHEMA_VERSION = 6

        /** The schema version that had no play counter. */
        private const val SCHEMA_BEFORE_PLAY_COUNT = 4

        /** The schema version that had no play counter. */
        private const val SCHEMA_BEFORE_LAST_PLAYED = 5

        @Volatile
        private var instance: AudioCatDatabase? = null

        fun get(context: Context): AudioCatDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }

        private fun build(context: Context): AudioCatDatabase =
            Room.databaseBuilder(context, AudioCatDatabase::class.java, NAME)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_4_5, MIGRATION_5_6)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        /**
         * Adds the play counter.
         *
         * A plain column addition: every other table, and every row in it, is
         * carried over untouched, so playlists and unlisted tracks survive the
         * upgrade.
         */
        private val MIGRATION_4_5 = object : Migration(SCHEMA_BEFORE_PLAY_COUNT, SCHEMA_BEFORE_LAST_PLAYED) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN play_count INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Adds the moment a track was last played.
         */
        private val MIGRATION_5_6 = object : Migration(SCHEMA_BEFORE_LAST_PLAYED, SCHEMA_VERSION) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN last_played_at INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
