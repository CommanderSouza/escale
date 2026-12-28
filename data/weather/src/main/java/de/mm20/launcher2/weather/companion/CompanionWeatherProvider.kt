// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.weather.companion

import de.mm20.launcher2.preferences.weather.WeatherLocation
import de.mm20.launcher2.weather.Forecast
import de.mm20.launcher2.weather.WeatherProvider
import local.escale.integrations.Answer
import local.escale.integrations.Integrations
import local.escale.integrations.SharedForecast

/**
 * The forecast of Weather, the companion app, so that only one of the two asks a weather service and both show the same. The app
 * knows the place, and says when it has something newer (`Integrations.forecastChanges`).
 */
class CompanionWeatherProvider(private val integrations: Integrations) : WeatherProvider {
    suspend fun getWeatherData(): List<Forecast>? = (integrations.forecast() as? Answer.Ready)?.value?.toForecasts()

    override suspend fun getWeatherData(location: WeatherLocation) = getWeatherData()
    override suspend fun getWeatherData(lat: Double, lon: Double) = getWeatherData()
    override suspend fun findLocation(query: String): List<WeatherLocation> = emptyList()

    companion object {
        const val Id = "local.weather.android"
    }
}

internal fun SharedForecast.toForecasts() = hours.map {
    Forecast(
        timestamp = it.time, temperature = it.temperature + 273.15, pressure = it.pressure, humidity = it.humidity?.toDouble(), icon = it.icon, condition = it.condition,
        clouds = it.clouds, windSpeed = it.wind, windDirection = it.direction, precipitation = it.rain, uvIndex = it.uv, night = it.night, location = place,
        provider = source, providerUrl = link, precipProbability = it.chance, updateTime = taken,
    )
}
