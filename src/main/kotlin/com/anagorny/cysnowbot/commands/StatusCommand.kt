package com.anagorny.cysnowbot.commands

import com.anagorny.cysnowbot.helpers.withErrorLogging
import com.anagorny.cysnowbot.models.AggregatedDataContainer
import com.anagorny.cysnowbot.services.DataHolder
import com.anagorny.cysnowbot.services.RateLimiter
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import org.telegram.telegrambots.meta.api.methods.ActionType
import org.telegram.telegrambots.meta.api.methods.send.SendMessage
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto
import org.telegram.telegrambots.meta.api.objects.InputFile
import org.telegram.telegrambots.meta.api.objects.User
import org.telegram.telegrambots.meta.api.objects.chat.Chat
import org.telegram.telegrambots.meta.generics.TelegramClient
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Component
class StatusCommand(
    private val dataHolder: DataHolder,
    rateLimiter: RateLimiter
) : RateLimitedCommand(
    "status",
    "Returns the latest roads conditions with capture from live camera",
    rateLimiter
) {

    override fun doExecute(sender: TelegramClient, user: User, chat: Chat, arguments: Array<out String>) {
        sentAction(sender, chat, ActionType.TYPING)
        val data = dataHolder.getData()

        // Only error out when there's truly nothing to show - don't drop a working photo/weather
        // just because road conditions failed to parse.
        val hasImage = data.cameraSnapshot.image?.exists() == true
        if (data.roadConditions.roads.isEmpty() && !hasImage && data.olympusWeatherStatus == null) {
            doError(ResponseErrorsType.NOT_PRESENT_ERR, sender, user, chat)
        } else {
            doResponse(sender, user, chat, data)
        }
    }

    private fun doError(
        error: ResponseErrorsType = ResponseErrorsType.ERROR,
        sender: TelegramClient,
        user: User,
        chat: Chat
    ) {
        withErrorLogging(
            { msg, e -> logger.error(e) { msg } },
            "Error while processing command from user='${user.userName}' to chat='{${chat.title}}'"
        ) {
            sender.execute(
                SendMessage.builder()
                    .chatId(chat.id.toString())
                    .text(error.errorMsg ?: ResponseErrorsType.ERROR.errorMsg!!)
                    .parseMode("HTML")
                    .build()
            )
        }
    }

    private fun doResponse(
        sender: TelegramClient,
        user: User,
        chat: Chat,
        data: AggregatedDataContainer
    ) {
        withErrorLogging(
            { msg, e -> logger.error(e) { msg } },
            "Error while processing command from user='${user.userName}' to chat=:'{${chat.title}}'"
        ) {
            if (data.cameraSnapshot.image == null || !data.cameraSnapshot.image.exists()) {
                sender.execute(
                    SendMessage.builder()
                        .chatId(chat.id.toString())
                        .text(makeCaption(data))
                        .parseMode("HTML")
                        .build()
                )
            } else {
                sender.executeWithResult(
                    SendPhoto.builder()
                        .chatId(chat.id.toString())
                        .photo(InputFile(data.cameraSnapshot.image))
                        .caption(makeCaption(data))
                        .parseMode("HTML")
                        .build()
                )
            }
        }
    }

    fun makeCaption(dataContainer: AggregatedDataContainer): String = buildString {
        val roadConditions = dataContainer.roadConditions
        val rcTitleSuffix =
            roadConditions.updatedAt?.let { " <i>(of ${it.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))})</i>" }
                ?: ""
        append("\n\n")
        append("<b>Cyprus Road Conditions${rcTitleSuffix}</b>")
        append("\n\n")
        if (roadConditions.roads.isEmpty()) {
            append("<i>Road conditions are temporarily unavailable.</i>").append("\n")
        } else {
            roadConditions.roads.forEach {
                append("${it.roadStatus?.icon ?: ""} <b>${it.src} - ${it.dst}</b> <i>(${it.roadStatus?.message})</i>").append(
                    "\n"
                )
            }
        }
        if (dataContainer.olympusWeatherStatus != null) {
            append("\n\n")
            val olympusWeather = dataContainer.olympusWeatherStatus
            append("<b>Weather - Top of Olympus</b>")
            append("\n\n")

            append("Common status: ").append(olympusWeather.emoji).append(" ").append("\n")
            append("Temperature: ").append(olympusWeather.temperature).append(makeUnit(olympusWeather.temperatureUnit))
                .append("\n")
            append("Humidity: ").append(olympusWeather.humidity).append(makeUnit(olympusWeather.humidityUnit))
                .append("\n")
            if (olympusWeather.snowDepth > 0) append("Snow depth: ").append(olympusWeather.snowDepth)
                .append(makeUnit(olympusWeather.snowDepthUnit)).append("\n")
            if (olympusWeather.rain > 0) append("Rain: ").append(olympusWeather.rain)
                .append(makeUnit(olympusWeather.rainUnit)).append("\n")
            if (olympusWeather.cloudCover > 0) append("Cloud cover: ").append(olympusWeather.cloudCover)
                .append(makeUnit(olympusWeather.cloudCoverUnit)).append("\n")
            if (olympusWeather.windSpeed > 0) append("Wind speed: ").append(olympusWeather.windSpeed)
                .append(makeUnit(olympusWeather.windSpeedUnit)).append("\n")
        }

    }

    private fun makeUnit(unit: String?): String = unit?.let {
        return@let if ("%" == it) {
            it
        } else {
            " $it"
        }
    } ?: ""

    companion object {
        val logger = KotlinLogging.logger {}
        enum class ResponseErrorsType(val errorMsg: String? = null) {
            NOT_PRESENT_ERR("Cyprus Road Conditions aren't present. It may be a technical error on server side."),
            ERROR("Internal error. I can't proceed your request")
        }
    }

}
