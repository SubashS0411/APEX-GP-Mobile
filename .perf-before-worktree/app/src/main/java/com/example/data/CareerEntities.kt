package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "career_profile")
data class CareerProfile(
    @PrimaryKey val id: Int = 1,
    val driverName: String,
    val driverCode: String,
    val helmetColorArgb: Long,
    val season: Int,
    val currentRound: Int,          // 1..6 (7 means Season Finale / Off-season window)
    val budget: Int,                // Prize & sponsor money ($)
    val rdPoints: Int,              // Research & Development points
    val reputation: Int,            // 0..100 driver market value
    val activeTeamId: String,
    val totalWins: Int = 0,
    val totalPodiums: Int = 0,
    val totalFastestLaps: Int = 0,
    val championships: Int = 0,
    val careerRaces: Int = 0,
    val offSeasonOpen: Boolean = false
)

@Entity(tableName = "teams")
data class TeamEntity(
    @PrimaryKey val id: String,
    val name: String,
    val shortName: String,
    val primaryColorArgb: Long,
    val accentColorArgb: Long,
    val aiDriverName: String,
    val aiDriverCode: String,
    val carNumber: Int,
    val tier: Int,                  // 1 (rookie) .. 4 (championship contender)
    val powerLevel: Int,            // 1..5
    val aeroLevel: Int,             // 1..5
    val chassisLevel: Int,          // 1..5
    val ersLevel: Int,              // 1..5
    val constructorPoints: Int = 0,
    val baseAiPace: Float           // 0.90 .. 0.98
)

@Entity(tableName = "contracts")
data class ContractEntity(
    @PrimaryKey val id: String,
    val teamId: String,
    val status: String,             // ACTIVE, OFFER, EXPIRED, REJECTED
    val baseSalaryPerRace: Int,
    val signingBonus: Int,
    val winBonus: Int,
    val podiumBonus: Int,
    val seasonsTotal: Int,
    val seasonsRemaining: Int,
    val objectiveRank: Int,         // Finish P<=objectiveRank in championship
    val teamSatisfaction: Int,      // 0..100
    val patience: Int,              // 0..100 negotiation patience
    val minReputation: Int          // Minimum reputation to negotiate cleanly
)

@Entity(tableName = "driver_standings")
data class DriverStandingEntity(
    @PrimaryKey val id: String,     // "player" or teamId for the 3 AI rivals
    val displayName: String,
    val code: String,
    val teamId: String,
    val colorArgb: Long,
    val isPlayer: Boolean,
    val points: Int = 0,
    val wins: Int = 0,
    val podiums: Int = 0,
    val fastestLaps: Int = 0
)

@Entity(tableName = "race_results")
data class RaceResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val season: Int,
    val round: Int,
    val circuitId: String,
    val circuitName: String,
    val teamId: String,
    val finishPosition: Int,
    val totalTimeSec: Float,
    val bestLapSec: Float,
    val gotFastestLap: Boolean,
    val prizeEarned: Int,
    val rdEarned: Int,
    val repDelta: Int,
    val timestamp: Long = System.currentTimeMillis()
)
