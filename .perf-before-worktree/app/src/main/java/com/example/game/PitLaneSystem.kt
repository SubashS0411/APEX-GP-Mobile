package com.example.game

import com.example.game.track.TrackGenerator
import com.example.game.vehicle.Vehicle
import kotlin.math.abs
import kotlin.math.min

/**
 * Manages the drive-in pit lane corridor along the main straight, automatic 80 km/h speed limiter,
 * fast 2.5-second Slick <-> Intermediate tyre stops, and compound/wetness recommendations.
 */
object PitLaneSystem {

    fun isInPitZone(t: Float): Boolean {
        return t >= GameConfig.PIT_LANE_ENTRY_T || t <= GameConfig.PIT_LANE_EXIT_T
    }

    fun isInPitBoxT(t: Float): Boolean {
        return t in GameConfig.PIT_BOX_T_MIN..GameConfig.PIT_BOX_T_MAX
    }

    fun isInPitLateral(lat: Float): Boolean {
        return lat in GameConfig.PIT_LANE_MIN_LAT..GameConfig.PIT_LANE_MAX_LAT
    }

    /**
     * Advances a car's pit-lane lifecycle (ON_TRACK -> IN_LANE -> BOXED -> EXITING -> ON_TRACK).
     * Invokes [onStopComplete] on the exact tick a pit stop finishes so audio/UI can trigger cues.
     */
    fun updateCar(
        car: Vehicle,
        track: TrackGenerator,
        weather: WeatherSystem,
        dt: Float,
        onStopComplete: (Vehicle) -> Unit = {}
    ) {
        val inZone = isInPitZone(car.trackT)
        val inLat = isInPitLateral(car.lateralOffset)

        when (car.pitState) {
            PitState.ON_TRACK -> {
                val inEntryCorridor = car.trackT >= GameConfig.PIT_LANE_ENTRY_T && car.trackT < GameConfig.PIT_BOX_T_MIN
                if (inEntryCorridor && inLat && car.forwardSpeed > 2f) {
                    car.pitState = PitState.IN_LANE
                    if (!car.isPlayer || !car.pitCompoundManuallySelected) {
                        car.pitTargetCompound = weather.recommendedCompound()
                    }
                }
            }

            PitState.IN_LANE -> {
                if (!inZone) {
                    car.pitState = PitState.ON_TRACK
                    return
                }
                // Gently align laterally toward the pit box line for forgiving mobile thumb play
                val sp = track.samples[car.trackIndex]
                val corr = (GameConfig.PIT_BOX_TARGET_LAT - car.lateralOffset).coerceIn(-2.5f, 2.5f)
                car.x += sp.nx * corr * min(1f, 3.5f * dt)
                car.z += sp.nz * corr * min(1f, 3.5f * dt)

                if (isInPitBoxT(car.trackT)) {
                    car.pitState = PitState.BOXED
                    car.pitTimerSec = GameConfig.PIT_STOP_DURATION_SEC
                    if (!car.isPlayer || !car.pitCompoundManuallySelected) {
                        car.pitTargetCompound = weather.recommendedCompound()
                    }
                    car.vx = 0f; car.vz = 0f; car.speed = 0f; car.forwardSpeed = 0f; car.lateralSpeed = 0f
                    car.angularVel = 0f
                }
            }

            PitState.BOXED -> {
                car.vx = 0f; car.vz = 0f; car.speed = 0f; car.forwardSpeed = 0f; car.lateralSpeed = 0f
                car.angularVel = 0f
                car.pitTimerSec -= dt
                if (car.pitTimerSec <= 0f) {
                    car.pitTimerSec = 0f
                    car.tyreCompound = car.pitTargetCompound
                    car.pitCompoundManuallySelected = false
                    car.tyreWear = 0f
                    car.pitStopsCompleted++
                    car.aiWantsPit = false
                    car.pitState = PitState.EXITING
                    // Launch out cleanly under pit speed limiter
                    val sp = track.samples[car.trackIndex]
                    car.heading = sp.heading
                    car.vx = kotlin.math.sin(sp.heading) * 14f
                    car.vz = kotlin.math.cos(sp.heading) * 14f
                    onStopComplete(car)
                }
            }

            PitState.EXITING -> {
                // Smoothly release once past the pit exit line or merged back onto asphalt
                if (car.trackT in GameConfig.PIT_LANE_EXIT_T..GameConfig.PIT_LANE_ENTRY_T || abs(car.lateralOffset) < GameConfig.ROAD_HALF_WIDTH - 0.5f) {
                    car.pitState = PitState.ON_TRACK
                }
            }
        }
    }

    /** Computes current live tyre grip multiplier given compound, track wetness, and wear. */
    fun tyreGripMultiplier(compound: TyreCompound, wetness: Float, wear: Float): Float {
        val w = wetness.coerceIn(0f, 1f)
        val base = when (compound) {
            TyreCompound.SLICK -> GameConfig.SLICK_DRY_GRIP + (GameConfig.SLICK_WET_GRIP - GameConfig.SLICK_DRY_GRIP) * w
            TyreCompound.INTERMEDIATE -> {
                // Inters peak on damp/wet asphalt and stay serviceable on bone dry
                val dryBlend = GameConfig.INTER_DRY_GRIP + (GameConfig.INTER_WET_GRIP - GameConfig.INTER_DRY_GRIP) * (w / 0.45f).coerceIn(0f, 1f)
                if (w > 0.75f) dryBlend - (w - 0.75f) * 0.16f else dryBlend
            }
        }
        val wearPenalty = (wear.coerceIn(0f, 1f) * 0.16f)
        return (base - wearPenalty).coerceIn(0.45f, 1.05f)
    }

    /** Returns true when a car's fitted compound strongly mismatches current track wetness. */
    fun isBoxRecommended(car: Vehicle, weather: WeatherSystem): Boolean {
        if (car.finished || car.pitState != PitState.ON_TRACK) return false
        val rec = weather.recommendedCompound()
        return rec != car.tyreCompound && (weather.wetness >= 0.32f || (car.tyreCompound == TyreCompound.INTERMEDIATE && weather.wetness <= 0.14f))
    }
}
