package com.centralis.launcher.core

/**
 * EDIT ME: values that depend on where you drive. The ones below are examples.
 *
 * Coordinates are only used until the first GPS fix (day/night theme and clock).
 * Station names label the tuner directory and the factory preset banks; presets can also be
 * saved and renamed in the radio screen.
 */
object OwnerDefaults {
    /** Brasília, as a neutral example. */
    const val LATITUDE = -15.7939
    const val LONGITUDE = -47.8828

    /** Label shown above the FM directory. */
    const val DIRECTORY_TITLE = "Rádios FM"

    /** Example FM dial: MHz to name. Replace with the stations of your city. */
    val fmStations: List<Pair<Float, String>> = listOf(
        88.1f to "Exemplo FM 1", 89.5f to "Exemplo FM 2", 90.3f to "Exemplo FM 3",
        92.1f to "Exemplo FM 4", 94.5f to "Exemplo FM 5", 96.3f to "Exemplo FM 6",
        98.7f to "Exemplo FM 7", 100.5f to "Exemplo FM 8", 102.1f to "Exemplo FM 9",
        104.7f to "Exemplo FM 10", 106.3f to "Exemplo FM 11", 107.9f to "Exemplo FM 12"
    )

    /** Example AM dial: kHz to name. */
    val amStations: List<Pair<Float, String>> = listOf(
        600f to "Exemplo AM 1", 800f to "Exemplo AM 2", 1000f to "Exemplo AM 3"
    )

    /** Preset banks, six entries each. */
    val presetsFm1: List<Float> = listOf(88.1f, 90.3f, 94.5f, 98.7f, 102.1f, 106.3f)
    val presetsFm2: List<Float> = listOf(89.5f, 92.1f, 96.3f, 100.5f, 104.7f, 107.9f)
    val presetsAm: List<Float> = listOf(600f, 700f, 800f, 900f, 1000f, 1100f)
}
