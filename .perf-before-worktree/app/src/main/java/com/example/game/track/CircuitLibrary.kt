package com.example.game.track

import com.example.game.CircuitDefinition
import com.example.game.CircuitTheme

/**
 * 6 unique procedural Grand Prix circuits per career season, each with distinct
 * Catmull-Rom spline geometry, corner profile, elevation, and visual atmosphere.
 */
object CircuitLibrary {
    val circuits: List<CircuitDefinition> = listOf(
        // Round 1: Riviera Coast — fast flowing coastal opener
        CircuitDefinition(
            id = "riviera",
            round = 1,
            name = "Riviera Coast",
            location = "Mediterranean",
            styleTag = "Balanced · Fast Sweepers",
            ctrlX = floatArrayOf(0f, 0f, 12f, 88f, 165f, 225f, 290f, 355f, 390f, 345f, 260f, 185f, 105f, 22f, -68f, -140f, -165f, -125f, -60f, -8f),
            ctrlY = floatArrayOf(0f, 0f, 0.5f, 2.0f, 3.8f, 4.5f, 2.8f, 1.4f, 0.8f, 1.6f, 3.2f, 4.2f, 2.5f, 1.1f, 0.6f, 1.5f, 2.6f, 1.4f, 0.4f, 0f),
            ctrlZ = floatArrayOf(-160f, 110f, 260f, 315f, 250f, 165f, 145f, 195f, 300f, 395f, 420f, 360f, 385f, 430f, 390f, 275f, 115f, -55f, -185f, -220f),
            theme = CircuitTheme(
                skyTopArgb = 0xFF1B5FA3L, skyBottomArgb = 0xFF8FD3F4L,
                hillFarArgb = 0xFF47697EL, hillNearArgb = 0xFF335B44L,
                groundArgb = 0xFF2B6037L, asphaltAArgb = 0xFF2E333CL, asphaltBArgb = 0xFF262B33L,
                kerbAArgb = 0xFFFF2A2AL, kerbBArgb = 0xFFF4F6F9L, sunColorArgb = 0xFFFFF8D6L,
                sunPosY = 0.24f, isNight = false,
                sponsorColors = listOf(0xFF00E5FFL, 0xFFFF2A2AL, 0xFFFACC15L, 0xFF22C55EL)
            )
        ),
        // Round 2: Alpine Ridge — technical hairpins & golden mountain light
        CircuitDefinition(
            id = "alpine",
            round = 2,
            name = "Alpine Ridge",
            location = "Highland Pass",
            styleTag = "Technical · Heavy Braking",
            ctrlX = floatArrayOf(0f, 0f, 35f, 110f, 140f, 95f, 145f, 240f, 305f, 285f, 210f, 145f, 65f, -20f, -95f, -145f, -175f, -135f, -65f, -5f),
            ctrlY = floatArrayOf(0f, 0f, 1.8f, 4.5f, 6.2f, 5.0f, 3.5f, 2.2f, 3.8f, 6.0f, 7.2f, 5.4f, 3.0f, 1.2f, 0.8f, 2.0f, 3.5f, 2.4f, 0.8f, 0f),
            ctrlZ = floatArrayOf(-150f, 90f, 230f, 250f, 175f, 105f, 50f, 80f, 170f, 275f, 340f, 315f, 355f, 390f, 325f, 200f, 55f, -95f, -195f, -210f),
            theme = CircuitTheme(
                skyTopArgb = 0xFF2B436EL, skyBottomArgb = 0xFFE9A462L,
                hillFarArgb = 0xFF52506BL, hillNearArgb = 0xFF394B38L,
                groundArgb = 0xFF2E4D2EL, asphaltAArgb = 0xFF2C2F37L, asphaltBArgb = 0xFF23262EL,
                kerbAArgb = 0xFFFF2A2AL, kerbBArgb = 0xFFF8FAFC, sunColorArgb = 0xFFFFC966L,
                sunPosY = 0.56f, isNight = false,
                sponsorColors = listOf(0xFFFACC15L, 0xFF00D2E6L, 0xFFE11D2EL, 0xFFF4F6F9L)
            )
        ),
        // Round 3: Solstice Night GP — floodlit desert circuit
        CircuitDefinition(
            id = "solstice",
            round = 3,
            name = "Solstice Night GP",
            location = "Desert Oasis",
            styleTag = "Night Race · High Traction",
            ctrlX = floatArrayOf(0f, 0f, 15f, 105f, 205f, 285f, 310f, 240f, 220f, 280f, 240f, 150f, 45f, -55f, -145f, -210f, -210f, -155f, -90f, -22f),
            ctrlY = floatArrayOf(0f, 0f, 0.2f, 0.5f, 0.8f, 0.4f, 0.2f, 0.5f, 0.9f, 0.6f, 0.3f, 0.5f, 0.8f, 0.4f, 0.2f, 0.5f, 0.7f, 0.4f, 0.2f, 0f),
            ctrlZ = floatArrayOf(-170f, 120f, 275f, 315f, 290f, 210f, 105f, 55f, -35f, -125f, -235f, -305f, -285f, -310f, -255f, -125f, 15f, -10f, -145f, -220f),
            theme = CircuitTheme(
                skyTopArgb = 0xFF04070FL, skyBottomArgb = 0xFF101C36L,
                hillFarArgb = 0xFF131926L, hillNearArgb = 0xFF211C18L,
                groundArgb = 0xFF2A231AL, asphaltAArgb = 0xFF1B1F27L, asphaltBArgb = 0xFF141820L,
                kerbAArgb = 0xFF00E5FFL, kerbBArgb = 0xFFF4F6F9L, sunColorArgb = 0xFFD9E6FFL,
                sunPosY = 0.28f, isNight = true,
                sponsorColors = listOf(0xFF00E5FFL, 0xFFE11D2EL, 0xFFFACC15L, 0xFF9333EAL)
            )
        ),
        // Round 4: Harbor Sunset — tight chicane & crimson horizon
        CircuitDefinition(
            id = "harbor",
            round = 4,
            name = "Harbor Sunset",
            location = "Pacific Bay",
            styleTag = "Street Chicane · Technical",
            ctrlX = floatArrayOf(0f, 0f, 6f, 75f, 130f, 195f, 265f, 330f, 335f, 275f, 210f, 145f, 105f, 65f, -25f, -125f, -195f, -165f, -100f, -35f),
            ctrlY = floatArrayOf(0f, 0f, 0.3f, 0.8f, 1.5f, 2.0f, 1.4f, 0.8f, 0.4f, 1.2f, 2.0f, 1.5f, 0.8f, 0.4f, 0.8f, 1.4f, 1.8f, 1.0f, 0.4f, 0f),
            ctrlZ = floatArrayOf(-155f, 95f, 240f, 285f, 245f, 275f, 245f, 165f, 55f, -15f, 20f, -65f, -155f, -245f, -275f, -245f, -135f, 10f, -135f, -220f),
            theme = CircuitTheme(
                skyTopArgb = 0xFF1F1D45L, skyBottomArgb = 0xFFD9534FL,
                hillFarArgb = 0xFF332A48L, hillNearArgb = 0xFF212C33L,
                groundArgb = 0xFF1B2B33L, asphaltAArgb = 0xFF232730L, asphaltBArgb = 0xFF1C2028L,
                kerbAArgb = 0xFFFF7A00L, kerbBArgb = 0xFFF4F6F9L, sunColorArgb = 0xFFFF6E4BL,
                sunPosY = 0.78f, isNight = true,
                sponsorColors = listOf(0xFFFF7A00L, 0xFF00E5FFL, 0xFFE11D2EL, 0xFF22C55EL)
            )
        ),
        // Round 5: Emerald Valley — sweeping roller-coaster esses
        CircuitDefinition(
            id = "emerald",
            round = 5,
            name = "Emerald Valley",
            location = "Northern Hills",
            styleTag = "Flowing Esses · Downforce",
            ctrlX = floatArrayOf(0f, 0f, 24f, 95f, 155f, 225f, 295f, 365f, 405f, 365f, 290f, 225f, 155f, 80f, 5f, -75f, -155f, -175f, -115f, -25f),
            ctrlY = floatArrayOf(0f, 0f, 1.4f, 3.2f, 5.2f, 4.0f, 2.2f, 3.4f, 5.8f, 6.6f, 4.8f, 3.2f, 2.0f, 3.4f, 4.8f, 3.6f, 1.8f, 0.8f, 0.4f, 0f),
            ctrlZ = floatArrayOf(-150f, 115f, 255f, 290f, 220f, 265f, 210f, 260f, 355f, 445f, 415f, 355f, 405f, 445f, 390f, 315f, 175f, 10f, -150f, -205f),
            theme = CircuitTheme(
                skyTopArgb = 0xFF245982L, skyBottomArgb = 0xFFA4CCE0L,
                hillFarArgb = 0xFF3E5E54L, hillNearArgb = 0xFF254B34L,
                groundArgb = 0xFF1F472BL, asphaltAArgb = 0xFF2A2F38L, asphaltBArgb = 0xFF22272FL,
                kerbAArgb = 0xFF22C55EL, kerbBArgb = 0xFFF4F6F9L, sunColorArgb = 0xFFFFF4D2L,
                sunPosY = 0.34f, isNight = false,
                sponsorColors = listOf(0xFF22C55EL, 0xFFFACC15L, 0xFF00E5FFL, 0xFFE11D2EL)
            )
        ),
        // Round 6: Tempio di Velocità — ultra-fast championship finale
        CircuitDefinition(
            id = "tempio",
            round = 6,
            name = "Tempio di Velocità",
            location = "Grand Finale",
            styleTag = "Top Speed · Championship",
            ctrlX = floatArrayOf(0f, 0f, 4f, 25f, 125f, 235f, 315f, 355f, 345f, 295f, 215f, 115f, -5f, -125f, -215f, -260f, -240f, -160f, -90f, -22f),
            ctrlY = floatArrayOf(0f, 0f, 0.2f, 0.6f, 1.0f, 0.8f, 0.4f, 0.6f, 1.2f, 1.6f, 1.0f, 0.5f, 0.2f, 0.5f, 1.0f, 1.4f, 0.9f, 0.4f, 0.2f, 0f),
            ctrlZ = floatArrayOf(-190f, 165f, 325f, 415f, 455f, 420f, 325f, 175f, 15f, -135f, -255f, -325f, -305f, -325f, -255f, -115f, 25f, 10f, -145f, -235f),
            theme = CircuitTheme(
                skyTopArgb = 0xFF1A2A52L, skyBottomArgb = 0xFFD99566L,
                hillFarArgb = 0xFF3E3852L, hillNearArgb = 0xFF2B3B2DL,
                groundArgb = 0xFF223C27L, asphaltAArgb = 0xFF262A33L, asphaltBArgb = 0xFF1E222AL,
                kerbAArgb = 0xFFE11D2EL, kerbBArgb = 0xFFFACC15L, sunColorArgb = 0xFFFFD580L,
                sunPosY = 0.62f, isNight = false,
                sponsorColors = listOf(0xFFE11D2EL, 0xFFFACC15L, 0xFF00E5FFL, 0xFF9333EAL)
            )
        )
    )

    fun byRound(round: Int): CircuitDefinition {
        val idx = ((round - 1) % circuits.size + circuits.size) % circuits.size
        return circuits[idx]
    }

    fun byId(id: String): CircuitDefinition {
        return circuits.firstOrNull { it.id == id } ?: circuits.first()
    }
}
