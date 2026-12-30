package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CareerProfile::class,
        TeamEntity::class,
        ContractEntity::class,
        DriverStandingEntity::class,
        RaceResultEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CareerDatabase : RoomDatabase() {
    abstract fun careerDao(): CareerDao

    companion object {
        @Volatile
        private var INSTANCE: CareerDatabase? = null

        fun getInstance(context: Context): CareerDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CareerDatabase::class.java,
                    "apex_gp_career.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
