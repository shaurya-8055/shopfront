package com.shaurya.shopfront.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

// Schema v1 holds every table later tasks need. Never add fallbackToDestructiveMigration:
// the owner phone's outbox must survive updates; add real Migrations instead.
@Database(
    entities = [
        CategoryEntity::class, ProductEntity::class, PhotoEntity::class, ProductFts::class,
        OutboxEntity::class, AttentionEntity::class, TapCountEntity::class, SyncStateEntity::class,
        CutoutMetricEntity::class, TapBatchEntity::class, DeferredChangeEntity::class, BulkHistoryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
    abstract fun outboxDao(): OutboxDao
    abstract fun miscDao(): MiscDao
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides @Singleton
    fun db(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "shopfront.db").build()

    @Provides fun catalogDao(db: AppDatabase): CatalogDao = db.catalogDao()
    @Provides fun outboxDao(db: AppDatabase): OutboxDao = db.outboxDao()
    @Provides fun miscDao(db: AppDatabase): MiscDao = db.miscDao()
}
