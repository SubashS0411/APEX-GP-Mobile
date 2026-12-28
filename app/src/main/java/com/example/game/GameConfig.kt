package com.example.game

/**
 * Master tuning constants for Apex Grand Prix.
 * Tweak handling, boost, physics, or AI skill here in one central file.
 */
object GameConfig {
    // Simulation loop rates
    const val FIXED_DT = 1f / 120f
    const val MAX_FRAME_DT = 0.05f
    const val HUD_PUSH_HZ = 12f
    const val HUD_PUSH_DT = 1f / HUD_PUSH_HZ

    // Race rules
    const val TOTAL_LAPS = 3
    const val GRID_SIZE = 4
    const val CHECKPOINT_COUNT = 12
    const val START_LIGHT_INTERVAL_SEC = 0.78f
    const val GO_HOLD_SEC = 1.0f

    // Track geometry (1 unit = 1 meter)
    const val TRACK_SAMPLES = 960
    const val ROAD_HALF_WIDTH = 7.0f        // ~14 m wide road
    const val KERB_WIDTH = 1.35f
    const val BARRIER_HALF_WIDTH = 12.2f

    // Vehicle handling & physics (scaled by Career R&D upgrades)
    const val BASE_TOP_SPEED = 89.0f        // ~320 km/h
    const val REVERSE_TOP_SPEED = 20.0f
    const val BASE_ENGINE_ACCEL = 35.0f
    const val THROTTLE_RAMP = 6.0f
    const val BRAKE_DECEL = 47.0f
    const val AERO_DRAG = 0.0022f
    const val DOWNFORCE_GRIP = 0.0048f
    const val BASE_LATERAL_GRIP = 34.0f
    const val DRIFT_REAR_GRIP = 0.34f       // Handbrake drift slip factor
    const val MAX_STEER_ANGLE = 0.54f
    const val MIN_STEER_ANGLE = 0.145f
    const val STEER_SPEED_FALLOFF = 0.028f
    const val STEER_SMOOTHING = 10.0f
    const val WHEELBASE = 3.4f

    // Boost / ERS settings
    const val BOOST_SPEED_BONUS = 11.5f     // +~41 km/h
    const val BOOST_ACCEL_BONUS = 16.5f
    const val BOOST_DRAIN_PER_SEC = 0.36f
    const val BOOST_RECHARGE_PER_SEC = 0.13f

    // 8-speed automatic gearbox thresholds (m/s)
    val GEAR_THRESHOLDS = floatArrayOf(0f, 16f, 27f, 38f, 49f, 60f, 71f, 81f, 112f)
    const val RPM_IDLE = 4200f
    const val RPM_MAX = 13200f

    // Collisions
    const val CAR_RADIUS = 1.55f
    const val BARRIER_BOUNCE = 0.35f
    const val CAR_RESTITUTION = 0.25f

    // Surface multipliers
    const val KERB_GRIP = 0.92f
    const val KERB_SPEED_CAP = 0.99f
    const val GRASS_GRIP = 0.45f
    const val GRASS_SPEED_CAP = 0.64f
    const val GRASS_DRAG = 3.5f
    const val GRAVEL_GRIP = 0.38f
    const val GRAVEL_SPEED_CAP = 0.42f
    const val GRAVEL_DRAG = 7.6f

    // AI tuning
    const val AI_RUBBER_BAND_MAX = 0.032f   // Mild ±3.2% fairness nudge
    const val AI_STUCK_SPEED = 2.0f
    const val AI_STUCK_RESPAWN_SEC = 3.0f
    const val AI_LOOKAHEAD_MIN = 12.0f
    const val AI_LOOKAHEAD_MAX = 28.0f
    const val AI_BRAKE_BUDGET = 33.0f
    const val AI_ACCEL_BUDGET = 24.0f

    // Dynamic weather, tyre compounds & drive-in pit lane tuning
    const val PIT_SPEED_LIMIT = 22.2f       // ~80 km/h
    const val PIT_STOP_DURATION_SEC = 2.5f  // Fast 2.5 s tyre swap
    const val PIT_LANE_ENTRY_T = 0.88f
    const val PIT_LANE_EXIT_T = 0.10f
    const val PIT_LANE_MIN_LAT = ROAD_HALF_WIDTH + 0.6f
    const val PIT_LANE_MAX_LAT = ROAD_HALF_WIDTH + 5.8f
    const val PIT_BOX_TARGET_LAT = ROAD_HALF_WIDTH + 3.4f
    const val PIT_BOX_T_MIN = 0.965f
    const val PIT_BOX_T_MAX = 0.992f
    const val WET_CROSSOVER_THRESHOLD = 0.30f
    const val SLICK_DRY_GRIP = 1.00f
    const val SLICK_WET_GRIP = 0.58f
    const val INTER_DRY_GRIP = 0.93f
    const val INTER_WET_GRIP = 0.95f
    const val SLICK_WEAR_RATE = 0.0022f
    const val INTER_DRY_WEAR_RATE = 0.0065f
    const val INTER_WET_WEAR_RATE = 0.0025f
}
