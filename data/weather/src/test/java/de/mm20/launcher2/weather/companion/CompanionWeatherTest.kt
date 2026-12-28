// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.weather.companion

import de.mm20.launcher2.weather.Forecast
import local.escale.integrations.SharedForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompanionWeatherTest {
    private val hour = SharedForecast.Hour(1_000, Forecast.RAIN, "Rain", true, 20.0, 1.5, 60, 3.0, 90.0, 1013.0, 0.0, 80, null)

    @Test
    fun `an hour of Weather becomes one of Escale`() {
        val forecast = SharedForecast("Curitiba", "Open-Meteo", "https://open-meteo.com/", 500, listOf(hour)).toForecasts().single()
        assertEquals(293.15, forecast.temperature, 0.001)
        assertEquals(1_000, forecast.timestamp)
        assertEquals(500, forecast.updateTime)
        assertEquals("Curitiba", forecast.location)
        assertEquals("Open-Meteo", forecast.provider)
        assertEquals(Forecast.RAIN, forecast.icon)
        assertEquals(60, forecast.precipProbability)
        assertEquals(80.0, forecast.humidity!!, 0.0)
        assertNull(forecast.clouds)
    }

    @Test
    fun `what the source does not tell stays unknown in the database`() {
        val kept = Forecast(SharedForecast("x", "y", "", 0, listOf(hour.copy(rain = null, chance = null, uv = null, humidity = null))).toForecasts().single().toDatabaseEntity())
        assertNull(kept.precipitation)
        assertNull(kept.precipProbability)
        assertNull(kept.uvIndex)
        assertNull(kept.humidity)
        assertEquals(20.0 + 273.15, kept.temperature, 0.001)
    }
}
