package com.example.game

/**
 * Master tuning constants for Apex Grand Prix.
 * Physical rigid-body, tyre, aero, drivetrain, surface, collision, and AI parameters.
 */
object GameConfig {
    // Simulation loop rates
    const val FIXED_DT = 1f / 120f
    const val MAX_SUBSTEPS_PER_FRAME = 5
    const val MAX_FRAME_DT = 0.05f
    const val AI_UPDATE_HZ = 30f
    const val AI_UPDATE_DT = 1f / AI_UPDATE_HZ
    const val HUD_PUSH_HZ = 10f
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
    const val RUNOFF_WIDTH = 1.25f
    const val BARRIER_HALF_WIDTH = 12.2f

    // Rigid-body chassis constants (Balanced open-wheel spec)
    const val GRAVITY = 9.81f
    const val CAR_MASS_KG = 798f
    const val YAW_INERTIA_KGM2 = 1280f
    const val WHEELBASE = 3.60f             // m
    const val TRACK_WIDTH = 1.62f           // m
    const val HALF_TRACK = TRACK_WIDTH * 0.5f
    const val COG_HEIGHT = 0.31f            // m
    const val STATIC_FRONT_SPLIT = 0.46f    // 46% front / 54% rear
    const val FRONT_AXLE_DIST = WHEELBASE * (1f - STATIC_FRONT_SPLIT) // 1.944 m
    const val REAR_AXLE_DIST = WHEELBASE * STATIC_FRONT_SPLIT         // 1.656 m
    const val CAR_LENGTH_M = 4.90f
    const val CAR_WIDTH_M = 2.00f
    const val CAR_HALF_LEN = CAR_LENGTH_M * 0.5f
    const val CAR_HALF_WID = CAR_WIDTH_M * 0.5f

    // Aero constants (tuned for ~2 g @ 80 km/h, ~4 g @ 250 km/h, 320-340 km/h top speed)
    const val AIR_DENSITY = 1.225f
    const val AERO_DRAG_COEFF = 0.50f       // Effective 0.5 * rho * CdA
    const val AERO_DOWNFORCE_COEFF = 2.48f  // Effective 0.5 * rho * ClA -> ~12.0 kN @ 250 km/h
    const val AERO_FRONT_BALANCE = 0.44f    // 44% front / 56% rear downforce (gentle understeer bias)
    const val DRS_DRAG_MULT = 0.84f
    const val DRS_DOWNFORCE_MULT = 0.82f
    const val SLIPSTREAM_MAX_DIST = 28.0f
    const val SLIPSTREAM_DRAG_REDUCTION = 0.14f

    // Vehicle top speeds & drivetrain (8-speed realistic gearbox)
    const val BASE_TOP_SPEED = 89.5f        // ~322 km/h (DRS -> ~335 km/h)
    const val REVERSE_TOP_SPEED = 20.0f
    const val WHEEL_RADIUS_M = 0.33f
    const val FINAL_DRIVE = 3.85f
    val GEAR_RATIOS = floatArrayOf(2.68f, 2.06f, 1.66f, 1.38f, 1.18f, 1.02f, 0.89f, 0.79f)
    val GEAR_THRESHOLDS = floatArrayOf(0f, 16f, 27f, 38f, 49f, 60f, 71f, 82f, 114f)
    const val RPM_IDLE = 4200f
    const val RPM_MAX = 13400f
    const val UPSHIFT_RPM = 12850f
    const val DOWNSHIFT_RPM = 8900f
    const val SHIFT_LOCKOUT_SEC = 0.08f
    const val PEAK_ENGINE_TORQUE_NM = 362f
    const val ENGINE_BRAKE_TORQUE_NM = 115f
    const val ERS_TORQUE_NM = 195f
    const val DRIVETRAIN_EFF = 0.90f
    const val THROTTLE_RAMP = 7.5f

    // Legacy compatibility aliases used by renderers/HUD
    const val BASE_ENGINE_ACCEL = 35.0f
    const val BRAKE_DECEL = 47.0f
    const val AERO_DRAG = 0.0022f
    const val DOWNFORCE_GRIP = 0.0048f
    const val BASE_LATERAL_GRIP = 20.5f

    // Brakes
    const val MAX_BRAKE_TORQUE_TOTAL_NM = 8200f
    const val BRAKE_FRONT_BIAS = 0.60f      // 60% front / 40% rear

    // Simplified Pacejka tyre constants
    const val TYRE_MU_DRY = 1.80f           // Balanced peak friction at nominal load
    const val TYRE_LOAD_SENS = 0.000032f    // Gentle load sensitivity fall-off
    const val TYRE_PACEJKA_C = 1.38f        // Shape factor (gentle post-peak fall-off)
    const val TYRE_PACEJKA_E = 0.25f        // Curvature factor
    const val LOW_SPEED_BLEND_MS = 5.0f     // Blend to kinematic model below 5 m/s

    // Steering & input handling
    const val DRIFT_REAR_GRIP = 0.36f       // Default handbrake drift rear grip factor
    const val MAX_STEER_ANGLE = 0.50f       // Low-speed max lock (~28.6°)
    const val MIN_STEER_ANGLE = 0.12f       // High-speed max lock (~6.9°)
    const val STEER_SPEED_FALLOFF = 0.036f
    const val STEER_ATTACK_RATE = 4.6f      // rad/s normalized digital attack
    const val STEER_RELEASE_RATE = 6.2f     // rad/s normalized digital return
    const val STEER_SMOOTHING = 10.0f
    const val ANALOG_DEADZONE = 0.05f
    const val COUNTER_STEER_GAIN = 0.32f

    // Boost / ERS energy settings
    const val BOOST_SPEED_BONUS = 9.0f      // +~32 km/h peak drag-limited bonus
    const val BOOST_ACCEL_BONUS = 16.5f
    const val BOOST_DRAIN_PER_SEC = 0.34f
    const val BOOST_RECHARGE_PER_SEC = 0.13f

    // Collisions
    const val CAR_RADIUS = 1.55f
    const val BARRIER_BOUNCE = 0.20f        // Restitution ~0.20
    const val BARRIER_FRICTION = 0.38f      // Coulomb wall scrape friction
    const val CAR_RESTITUTION = 0.22f
    const val CAR_FRICTION = 0.25f

    // Surface multipliers (grip + rolling resistance coeff + vertical shake)
    const val KERB_GRIP = 0.88f
    const val KERB_ROLL = 0.045f
    const val RUNOFF_GRIP = 0.82f
    const val RUNOFF_ROLL = 0.055f
    const val GRASS_GRIP = 0.34f
    const val GRASS_ROLL = 0.46f
    const val GRAVEL_GRIP = 0.30f
    const val GRAVEL_ROLL = 0.68f
    const val SAND_GRIP = 0.26f
    const val SAND_ROLL = 0.85f
    const val ASPHALT_ROLL = 0.015f

    // Legacy surface constants kept for any read-only references
    const val KERB_SPEED_CAP = 0.99f
    const val GRASS_SPEED_CAP = 0.64f
    const val GRASS_DRAG = 3.5f
    const val GRAVEL_SPEED_CAP = 0.42f
    const val GRAVEL_DRAG = 7.6f

    // AI tuning (uses new tyre lateral acceleration curve directly)
    const val AI_RUBBER_BAND_MAX = 0.030f   // ±3.0% fairness nudge
    const val AI_STUCK_SPEED = 2.0f
    const val AI_STUCK_RESPAWN_SEC = 3.0f
    const val AI_LOOKAHEAD_MIN = 12.0f
    const val AI_LOOKAHEAD_MAX = 28.0f
    const val AI_BRAKE_BUDGET = 26.0f
    const val AI_ACCEL_BUDGET = 14.5f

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
