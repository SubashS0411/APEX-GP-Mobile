package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CareerDao {
    @Query("SELECT * FROM career_profile WHERE id = 1")
    fun observeProfile(): Flow<CareerProfile?>

    @Query("SELECT * FROM career_profile WHERE id = 1")
    suspend fun getProfile(): CareerProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: CareerProfile)

    @Query("SELECT * FROM teams ORDER BY tier DESC")
    fun observeTeams(): Flow<List<TeamEntity>>

    @Query("SELECT * FROM teams ORDER BY tier DESC")
    suspend fun getTeams(): List<TeamEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTeams(teams: List<TeamEntity>)

    @Update
    suspend fun updateTeam(team: TeamEntity)

    @Query("SELECT * FROM contracts")
    fun observeContracts(): Flow<List<ContractEntity>>

    @Query("SELECT * FROM contracts")
    suspend fun getContracts(): List<ContractEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContract(contract: ContractEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContracts(contracts: List<ContractEntity>)

    @Query("DELETE FROM contracts")
    suspend fun clearContracts()

    @Query("SELECT * FROM driver_standings ORDER BY points DESC, wins DESC, podiums DESC")
    fun observeStandings(): Flow<List<DriverStandingEntity>>

    @Query("SELECT * FROM driver_standings ORDER BY points DESC, wins DESC, podiums DESC")
    suspend fun getStandings(): List<DriverStandingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStandings(entries: List<DriverStandingEntity>)

    @Query("DELETE FROM driver_standings")
    suspend fun clearStandings()

    @Query("SELECT * FROM race_results ORDER BY season DESC, round DESC")
    fun observeResults(): Flow<List<RaceResultEntity>>

    @Query("SELECT * FROM race_results ORDER BY season DESC, round DESC")
    suspend fun getResults(): List<RaceResultEntity>

    @Query("SELECT COUNT(*) FROM race_results WHERE season = :season AND round = :round")
    suspend fun countResultsForRound(season: Int, round: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertResult(result: RaceResultEntity)

    @Query("DELETE FROM career_profile")
    suspend fun clearProfile()

    @Query("DELETE FROM teams")
    suspend fun clearTeams()

    @Query("DELETE FROM race_results")
    suspend fun clearResults()
}
