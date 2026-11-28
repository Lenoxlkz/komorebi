package app.komorebi.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Room database (spec §6). Schema v1 is frozen in `app/schemas/` (exported
 * via the KSP `room.schemaLocation` argument); migrations are written
 * against it from F1 on.
 */
@Database(
    entities = [
        ItemEntity::class,
        CategoryEntity::class,
        ItemCategoryCrossRefEntity::class,
        ChapterEntity::class,
        UpdateEventEntity::class,
        HistoryEntity::class,
        PluginEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun chapterDao(): ChapterDao
    abstract fun updateEventDao(): UpdateEventDao
    abstract fun historyDao(): HistoryDao
    abstract fun pluginDao(): PluginDao
    abstract fun categoryDao(): CategoryDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "komorebi.db")
                .build()
    }
}
