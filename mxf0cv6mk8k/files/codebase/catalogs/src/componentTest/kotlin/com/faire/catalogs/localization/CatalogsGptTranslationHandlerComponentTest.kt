package com.faire.catalogs.localization

import com.faire.catalogs.localization.service.CatalogsGptTranslationHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.resilience.Resilience
import com.faire.resilience.Retry
import com.faire.settings.LocalizationSetting.GPT_RESPONSE_LENGTH_THRESHOLD_MULTIPLIER
import com.faire.settings.LocalizationSetting.GPT_TRANSLATION_MODEL_NAME
import com.faire.settings.LocalizationSetting.GPT_TRANSLATION_REASONING_EFFORT
import com.faire.settings.Settings
import com.faire.vendor.portkey.FakePortkeyClient
import com.faire.vendor.portkey.PortkeyException
import com.faire.vendor.portkey.ReasoningEffort
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REQUESTING_SERVICE = "catalogs-test"
private const val GPT_4O_MODEL = "gpt-4o-2024-08-06"
private const val DEFAULT_LENGTH_MULTIPLIER = 3

/**
 * Pins the four behaviors callers of [CatalogsGptTranslationHandler] depend on: the
 * `applicationName` tag sent to Portkey (drives dashboard slicing), model-driven temperature,
 * reasoning-effort selection across model/setting combinations, and `PortkeyException` retry
 * classification.
 *
 * Lightweight by design: directly instantiates the SUT with a [FakePortkeyClient] (real fake,
 * captures requests) and mocked [Settings] + [Resilience]. The [Resilience] mock collapses
 * `retry(...).execute(name, block)` to just invoking the block, except where a test needs to
 * inspect the configured `retryExceptions`.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsGptTranslationHandlerComponentTest {
    private lateinit var portkeyClient: FakePortkeyClient
    private lateinit var settings: Settings
    private lateinit var resilience: Resilience
    private lateinit var handler: CatalogsGptTranslationHandler

    @BeforeEach
    fun setUp() {
        portkeyClient = FakePortkeyClient()
        settings = mockk(relaxed = false)
        resilience = mockk()

        every { settings.get(GPT_RESPONSE_LENGTH_THRESHOLD_MULTIPLIER) } returns DEFAULT_LENGTH_MULTIPLIER

        // Pass-through retry so each Portkey call runs the block exactly once; tests that care
        // about `retryExceptions` configuration capture it explicitly. The block returns `String`
        // (the translated text), not the raw ChatCompletionResponse.
        val retryStub = mockk<Retry>()
        every {
            resilience.retry(any(), any(), any(), any())
        } returns retryStub
        every {
            retryStub.execute<String>(any(), any())
        } answers {
            val block = arg<() -> String>(1)
            block()
        }

        handler = CatalogsGptTranslationHandler(
            portkeyClient = portkeyClient,
            settings = settings,
            resilience = resilience,
        )
    }

    @Test
    fun `tags Portkey request with catalogs-gpt-translation-handler applicationName`() {
        stubModelSettings(model = GPT_4O_MODEL, reasoningEffort = "")

        handler.translate(
            sourceLocale = LocaleKey.ENGLISH,
            targetLocale = LocaleKey.FRENCH,
            text = "hello",
            requestingService = REQUESTING_SERVICE,
        )

        assertThat(portkeyClient.lastChatCompletionApplicationName)
            .isEqualTo("catalogs-gpt-translation-handler")
    }

    @Test
    fun `uses temperature 1_0 for gpt-5 family models`() {
        stubModelSettings(model = "gpt-5-mini", reasoningEffort = "low")

        handler.translate(
            sourceLocale = LocaleKey.ENGLISH,
            targetLocale = LocaleKey.GERMAN,
            text = "hello",
            requestingService = REQUESTING_SERVICE,
        )

        assertThat(portkeyClient.lastChatCompletionTemperature).isEqualTo(1.0)
    }

    @Test
    fun `uses temperature 0_0 for non gpt-5 models`() {
        stubModelSettings(model = GPT_4O_MODEL, reasoningEffort = "")

        handler.translate(
            sourceLocale = LocaleKey.ENGLISH,
            targetLocale = LocaleKey.GERMAN,
            text = "hello",
            requestingService = REQUESTING_SERVICE,
        )

        assertThat(portkeyClient.lastChatCompletionTemperature).isEqualTo(0.0)
    }

    @Test
    fun `passes reasoning effort enum on reasoning-capable model when setting matches a known value`() {
        stubModelSettings(model = "gpt-5-mini", reasoningEffort = "low")

        handler.translate(
            sourceLocale = LocaleKey.ENGLISH,
            targetLocale = LocaleKey.SPANISH,
            text = "hello",
            requestingService = REQUESTING_SERVICE,
        )

        assertThat(portkeyClient.lastChatCompletionReasoningEffort).isEqualTo(ReasoningEffort.LOW)
    }

    @Test
    fun `passes null reasoning effort on reasoning-capable model when setting is empty`() {
        stubModelSettings(model = "gpt-5-mini", reasoningEffort = "")

        handler.translate(
            sourceLocale = LocaleKey.ENGLISH,
            targetLocale = LocaleKey.SPANISH,
            text = "hello",
            requestingService = REQUESTING_SERVICE,
        )

        assertThat(portkeyClient.lastChatCompletionReasoningEffort).isNull()
    }

    @Test
    fun `passes null reasoning effort on reasoning-capable model when setting is unknown`() {
        stubModelSettings(model = "gpt-5-mini", reasoningEffort = "unrecognized-effort")

        handler.translate(
            sourceLocale = LocaleKey.ENGLISH,
            targetLocale = LocaleKey.SPANISH,
            text = "hello",
            requestingService = REQUESTING_SERVICE,
        )

        assertThat(portkeyClient.lastChatCompletionReasoningEffort).isNull()
    }

    @Test
    fun `passes null reasoning effort on non-reasoning model regardless of setting value`() {
        // Setting has a value the framework knows about, but the model can't use reasoning effort
        // — so the router should suppress the setting entirely.
        stubModelSettings(model = GPT_4O_MODEL, reasoningEffort = "high")

        handler.translate(
            sourceLocale = LocaleKey.ENGLISH,
            targetLocale = LocaleKey.SPANISH,
            text = "hello",
            requestingService = REQUESTING_SERVICE,
        )

        assertThat(portkeyClient.lastChatCompletionReasoningEffort).isNull()
    }

    @Test
    fun `Portkey branch configures retry to catch Exception which subsumes PortkeyException`() {
        stubModelSettings(model = GPT_4O_MODEL, reasoningEffort = "")
        var capturedRetryExceptions: Set<Class<out Throwable>>? = null
        val retryStub = mockk<Retry>()
        every {
            resilience.retry(any(), any(), any(), any())
        } answers {
            capturedRetryExceptions = thirdArg()
            retryStub
        }
        every {
            retryStub.execute<String>(any(), any())
        } answers {
            val block = arg<() -> String>(1)
            block()
        }

        handler.translate(
            sourceLocale = LocaleKey.ENGLISH,
            targetLocale = LocaleKey.FRENCH,
            text = "hello",
            requestingService = REQUESTING_SERVICE,
        )

        // `Exception::class.java` covers `PortkeyException` because PortkeyException : Exception.
        // Test pins this so a future tightening (e.g. switching to IOException) can't silently
        // drop Portkey-specific failures from the retry policy.
        assertThat(capturedRetryExceptions).contains(Exception::class.java)
        assertThat(requireNotNull(capturedRetryExceptions)).anyMatch { it.isAssignableFrom(PortkeyException::class.java) }
    }

    @Test
    fun `propagates PortkeyException from PortkeyClient through the retry block`() {
        stubModelSettings(model = GPT_4O_MODEL, reasoningEffort = "")
        portkeyClient.setFailNextChatCompletion(true)

        assertThatThrownBy {
            handler.translate(
                sourceLocale = LocaleKey.ENGLISH,
                targetLocale = LocaleKey.FRENCH,
                text = "hello",
                requestingService = REQUESTING_SERVICE,
            )
        }.isInstanceOf(PortkeyException::class.java)
    }

    private fun stubModelSettings(model: String, reasoningEffort: String) {
        every { settings.get(GPT_TRANSLATION_MODEL_NAME) } returns model
        every { settings.get(GPT_TRANSLATION_REASONING_EFFORT) } returns reasoningEffort
    }
}
