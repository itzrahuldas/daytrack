package com.example.daytrack.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 1 to 2 (Phase 8): where each photo came from and when it was taken, and a name for each check-in slot.
 * Existing rows keep everything; photos taken so far came from the camera, captured when they were saved.
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `day` ADD COLUMN `planSource` TEXT")
        db.execSQL("ALTER TABLE `day` ADD COLUMN `planCapturedAt` INTEGER")
        db.execSQL("ALTER TABLE `check_in` ADD COLUMN `label` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `check_in` ADD COLUMN `photoSource` TEXT")
        db.execSQL("ALTER TABLE `check_in` ADD COLUMN `photoCapturedAt` INTEGER")
        db.execSQL("UPDATE `day` SET `planSource` = 'CAMERA', `planCapturedAt` = `planSavedAt` WHERE `planPhotoPath` IS NOT NULL")
        db.execSQL("UPDATE `check_in` SET `photoSource` = 'CAMERA', `photoCapturedAt` = `doneAt` WHERE `photoPath` IS NOT NULL")
    }
}

/**
 * Version 2 to 3 (Phase 11): each day records which schedule it used (weekday or weekend) and a copy of that schedule.
 * Existing days used the one and only schedule, which is now the weekday one; they have no copy (it is read from the
 * settings when needed). Holiday days need no column: they use the new status text HOLIDAY.
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `day` ADD COLUMN `scheduleKind` TEXT NOT NULL DEFAULT 'WEEKDAY'")
        db.execSQL("ALTER TABLE `day` ADD COLUMN `scheduleSnapshot` TEXT")
    }
}

/**
 * Version 3 to 4 (Phase 12): the diamond ledger. Existing tables are untouched; the ledger starts empty and is
 * filled by the diamond rules the next time past days are finalized.
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `diamond_ledger` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`date` TEXT NOT NULL, `change` INTEGER NOT NULL, `reason` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_diamond_ledger_date_reason` ON `diamond_ledger` (`date`, `reason`)")
    }
}

/**
 * Version 4 to 5 (Phase 13 Step B): the text read from diary photos (ocr_text), its full-text search index
 * (ocr_text_fts, kept in step by triggers) and the tasks of a day's plan (plan_task). Existing tables are untouched;
 * the new ones start empty and are filled by the OCR worker.
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ocr_text` (`photoPath` TEXT NOT NULL, `date` TEXT NOT NULL, `isPlan` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, `fullText` TEXT NOT NULL, `linesJson` TEXT NOT NULL, `recognizedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`photoPath`))",
        )
        db.execSQL(
            "CREATE VIRTUAL TABLE IF NOT EXISTS `ocr_text_fts` USING FTS4(`fullText` TEXT NOT NULL, tokenize=unicode61, content=`ocr_text`)",
        )
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_ocr_text_fts_BEFORE_UPDATE BEFORE UPDATE ON `ocr_text` BEGIN DELETE FROM `ocr_text_fts` WHERE `docid`=OLD.`rowid`; END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_ocr_text_fts_BEFORE_DELETE BEFORE DELETE ON `ocr_text` BEGIN DELETE FROM `ocr_text_fts` WHERE `docid`=OLD.`rowid`; END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_ocr_text_fts_AFTER_UPDATE AFTER UPDATE ON `ocr_text` BEGIN INSERT INTO `ocr_text_fts`(`docid`, `fullText`) VALUES (NEW.`rowid`, NEW.`fullText`); END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_ocr_text_fts_AFTER_INSERT AFTER INSERT ON `ocr_text` BEGIN INSERT INTO `ocr_text_fts`(`docid`, `fullText`) VALUES (NEW.`rowid`, NEW.`fullText`); END")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `plan_task` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, " +
                "`text` TEXT NOT NULL, `position` INTEGER NOT NULL, `done` INTEGER NOT NULL, `source` TEXT NOT NULL, " +
                "FOREIGN KEY(`date`) REFERENCES `day`(`date`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_task_date` ON `plan_task` (`date`)")
    }
}

/**
 * Version 5 to 6 (Phase 17): quote_history, the days each quote was shown, so none repeats within 30 days.
 * Existing tables are untouched; the new one starts empty.
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `quote_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`quoteKey` TEXT NOT NULL, `shownOn` TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_quote_history_shownOn` ON `quote_history` (`shownOn`)")
    }
}

/**
 * The app's SQLite database. The schema is exported to app/schemas on every build.
 * Never add fallbackToDestructiveMigration(): it would wipe the user's history. Write a Migration instead.
 */
@Database(
    entities = [
        Day::class, CheckIn::class, Review::class, AlarmLog::class, DiamondEntry::class,
        OcrText::class, OcrTextFts::class, PlanTask::class, QuoteHistory::class,
    ],
    version = AppDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dayDao(): DayDao
    abstract fun checkInDao(): CheckInDao
    abstract fun reviewDao(): ReviewDao
    abstract fun alarmLogDao(): AlarmLogDao
    abstract fun diamondDao(): DiamondDao
    abstract fun ocrDao(): OcrDao
    abstract fun planTaskDao(): PlanTaskDao
    abstract fun quoteHistoryDao(): QuoteHistoryDao

    companion object {
        /** The current database version. A backup from a newer one is refused. */
        const val VERSION = 6

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "daytrack.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
    }
}
