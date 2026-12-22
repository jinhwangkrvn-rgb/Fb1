package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        VirtualSpaceEntity::class,
        ClonedAppEntity::class,
        ContainerProfileEntity::class,
        VpnServerEntity::class,
        SpaceTaskEntity::class,
        FacebookAccountEntity::class,
        AiAgentEntity::class
    ],
    version = 11,
    exportSchema = false
)
abstract class PrismVaultDatabase : RoomDatabase() {
    abstract fun virtualSpaceDao(): VirtualSpaceDao
    abstract fun clonedAppDao(): ClonedAppDao
    abstract fun containerProfileDao(): ContainerProfileDao
    abstract fun vpnServerDao(): VpnServerDao
    abstract fun spaceTaskDao(): SpaceTaskDao
    abstract fun facebookAccountDao(): FacebookAccountDao
    abstract fun aiAgentDao(): AiAgentDao

    companion object {
        @Volatile
        private var INSTANCE: PrismVaultDatabase? = null

        fun getInstance(context: Context): PrismVaultDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PrismVaultDatabase::class.java,
                    "prism_vault_containers.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
