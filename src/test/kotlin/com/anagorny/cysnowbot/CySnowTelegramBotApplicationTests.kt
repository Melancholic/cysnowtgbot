package com.anagorny.cysnowbot

import com.anagorny.cysnowbot.commands.HelpCommand
import com.anagorny.cysnowbot.commands.StartCommand
import com.anagorny.cysnowbot.commands.StatusCommand
import com.anagorny.cysnowbot.commands.StopCommand
import com.anagorny.cysnowbot.config.CachingConfig.Companion.CAMERA_SNAPSHOT_CACHE_NAME
import com.anagorny.cysnowbot.config.CachingConfig.Companion.ROAD_CONDITION_CACHE_NAME
import com.anagorny.cysnowbot.config.CachingConfig.Companion.WEATHER_STATUS_CACHE_NAME
import com.anagorny.cysnowbot.config.SystemProperties
import com.anagorny.cysnowbot.config.TelegramProperties
import com.anagorny.cysnowbot.models.CameraSnapshotContainer
import com.anagorny.cysnowbot.models.RoadConditionsContainer
import com.anagorny.cysnowbot.models.WeatherStatus
import com.anagorny.cysnowbot.services.DataHolder
import com.anagorny.cysnowbot.services.Fetcher
import com.anagorny.cysnowbot.services.MainTelegramBotService
import com.anagorny.cysnowbot.services.WeatherEmojiResolver
import com.anagorny.cysnowbot.services.impl.CameraSnapshotFetcherImpl
import com.anagorny.cysnowbot.services.impl.DataHolderImpl
import com.anagorny.cysnowbot.services.impl.RoadConditionsFetcherImpl
import com.anagorny.cysnowbot.services.impl.WeatherStatusFetcherImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import org.junit.jupiter.api.Test
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cache.CacheManager
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.web.client.RestClient
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Guards against Spring wiring regressions (missing beans, bad config properties,
// Jackson/RestClient/telegrambots breakage) across the Boot/telegrambots version
// bumps. `localhost` profile disables rate limiting; token/chat properties are dummy values,
// nothing in this test talks to the network (see NoOpTelegramBotInitializerConfig).
@SpringBootTest(
    properties = [
        "TG_BOT_TOKEN=test:token",
        "TG_BOT_NAME=test_bot",
        "TG_CHANNEL_ID=1",
        "WORK_DIR=.",
        "spring.main.allow-bean-definition-overriding=true",
    ]
)
@ActiveProfiles("localhost")
@Import(NoOpTelegramBotInitializerConfig::class)
class CySnowTelegramBotApplicationTests {

    @Autowired
    lateinit var context: ConfigurableApplicationContext

    @Autowired
    lateinit var bot: MainTelegramBotService

    @Autowired
    lateinit var cameraSnapshotFetcher: Fetcher<CameraSnapshotContainer>

    @Autowired
    lateinit var roadConditionsFetcher: Fetcher<RoadConditionsContainer>

    @Autowired
    lateinit var weatherStatusFetcher: Fetcher<WeatherStatus>

    @Autowired
    lateinit var dataHolder: DataHolder

    @Autowired
    lateinit var httpClientSettings: HttpClientSettings

    @Autowired
    lateinit var restClientBuilder: RestClient.Builder

    @Autowired
    lateinit var cacheManager: CacheManager

    @Autowired
    @Qualifier("mainFlowCoroutineScope")
    lateinit var mainFlowCoroutineScope: CoroutineScope

    @Autowired
    lateinit var systemProperties: SystemProperties

    @Autowired
    lateinit var telegramProperties: TelegramProperties

    @Autowired
    lateinit var weatherEmojiResolver: WeatherEmojiResolver

    @Test
    fun `context is active and running`() {
        assertTrue(context.isActive)
        assertTrue(context.isRunning)
    }

    @Test
    fun `all bot commands are registered`() {
        val commands = bot.registeredCommands.associateBy { it.commandIdentifier }

        assertEquals(setOf("start", "help", "stop", "status"), commands.keys)
        assertIs<StartCommand>(commands["start"])
        assertIs<HelpCommand>(commands["help"])
        assertIs<StopCommand>(commands["stop"])
        assertIs<StatusCommand>(commands["status"])
    }

    @Test
    fun `fetchers are injected by generic type`() {
        // Beans may be caching proxies, so check the target class rather than the instance.
        assertTrue(CameraSnapshotFetcherImpl::class.java.isAssignableFrom(targetClass(cameraSnapshotFetcher)))
        assertTrue(RoadConditionsFetcherImpl::class.java.isAssignableFrom(targetClass(roadConditionsFetcher)))
        assertTrue(WeatherStatusFetcherImpl::class.java.isAssignableFrom(targetClass(weatherStatusFetcher)))
        assertIs<DataHolderImpl>(dataHolder)
    }

    @Test
    fun `http clients use the configured timeouts`() {
        assertEquals(systemProperties.timeouts.connect, httpClientSettings.connectTimeout())
        assertEquals(systemProperties.timeouts.read, httpClientSettings.readTimeout())
        assertEquals(Duration.ofSeconds(1), httpClientSettings.connectTimeout())
        assertEquals(Duration.ofSeconds(2), httpClientSettings.readTimeout())
        assertNotNull(restClientBuilder.build())
    }

    @Test
    fun `fetcher caches are registered`() {
        listOf(CAMERA_SNAPSHOT_CACHE_NAME, ROAD_CONDITION_CACHE_NAME, WEATHER_STATUS_CACHE_NAME).forEach {
            assertNotNull(cacheManager.getCache(it), "cache '$it' is missing")
        }
    }

    @Test
    fun `main coroutine scope is active`() {
        assertTrue(mainFlowCoroutineScope.isActive)
    }

    @Test
    fun `configuration properties are bound`() {
        assertEquals("test_bot", telegramProperties.bot.name)
        assertEquals("test:token", telegramProperties.bot.token)
        assertEquals(".", systemProperties.workDir)
        assertFalse(systemProperties.rateLimiting.enabled, "localhost profile should disable rate limiting")
        assertEquals("☀️", weatherEmojiResolver.resolveEmojiByCode(0), "weather-codes.yml should be imported")
    }

    private fun targetClass(bean: Any): Class<*> =
        AopUtils.getTargetClass(bean)
}
