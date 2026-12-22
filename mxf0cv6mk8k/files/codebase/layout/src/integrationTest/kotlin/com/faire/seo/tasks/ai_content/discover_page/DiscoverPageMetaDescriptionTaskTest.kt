package com.faire.seo.tasks.ai_content.discover_page

import com.faire.address.Country
import com.faire.ai.bridge.models.GPTModel
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import com.faire.seo.providers.DiscoverPageAiContent
import com.faire.seo.providers.DiscoverPageAiContentProvider
import com.faire.seo.providers.DiscoverPageAiContentProvider.DiscoverPageKey
import com.faire.seo.providers.internal_pipeline.PopularQueryDynamoProvider
import com.faire.seo.providers.internal_pipeline.PopularQueryDynamoProvider.Companion.PopularQuery
import com.faire.tasks.TestTaskRunner
import com.faire.vendor.portkey.FakePortkeyClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val QUERY = "candle"
private const val EXISTING_GPT_MODEL = "gpt-4o-mini"
private const val GENERATED_META_DESCRIPTION = "Shop wholesale candles and more for your store on Faire."
private val REQUESTED_GPT_MODEL = GPTModel.GPT_4_OMNI_2024_08_06.modelName
private val USA_LOCALE = LocaleKey(Country.USA, Language.ENG)
private val GBR_LOCALE = LocaleKey(Country.GBR, Language.ENG)
private val CAN_LOCALE = LocaleKey(Country.CAN, Language.ENG)
private val JOB = DiscoverPageMetaDescriptionJob(query = QUERY, country = Country.USA, language = Language.ENG)

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageMetaDescriptionTaskTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var portkeyClient: FakePortkeyClient

    @Inject
    private lateinit var discoverPageAiContentProvider: DiscoverPageAiContentProvider

    @Inject
    private lateinit var popularQueryDynamoProvider: PopularQueryDynamoProvider

    @BeforeEach
    fun setUp() {
        portkeyClient.reset()
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `task publishes normalized jobs for usa, gbr, and can queries without a meta description`() {
        val existingMetaDescription = DiscoverPageAiContent(
            gptModel = EXISTING_GPT_MODEL,
            metaDescriptionAiText = "Existing meta description.",
        )
        dataProviderTester.insertIntoDynamo(
            discoverPageAiContentProvider,
            mapOf(
                DiscoverPageKey(USA_LOCALE, "candle holder") to existingMetaDescription,
                DiscoverPageKey(GBR_LOCALE, "tea lights") to existingMetaDescription,
                DiscoverPageKey(CAN_LOCALE, "votive candles") to existingMetaDescription,
            ),
        )
        dataProviderTester.insertIntoDynamo(
            popularQueryDynamoProvider,
            mapOf(
                USA_LOCALE to 1 to PopularQuery("Candle-Holder"),
                USA_LOCALE to 2 to PopularQuery("Soy-Candles"),
                GBR_LOCALE to 1 to PopularQuery("Tea-Lights"),
                GBR_LOCALE to 2 to PopularQuery("Pillar-Candles"),
                CAN_LOCALE to 1 to PopularQuery("Votive-Candles"),
                CAN_LOCALE to 2 to PopularQuery("Beeswax-Candles"),
                LocaleKey(Country.DEU, Language.DEU) to 1 to PopularQuery("kerze"),
            ),
        )

        taskRunner.runTask<DiscoverPageMetaDescriptionTask>()

        assertThat(jobPublisher.publishedJobs<DiscoverPageMetaDescriptionJob>())
            .containsExactly(
                DiscoverPageMetaDescriptionJob(
                    query = "soy candles",
                    country = Country.USA,
                    language = Language.ENG,
                ),
                DiscoverPageMetaDescriptionJob(
                    query = "pillar candles",
                    country = Country.GBR,
                    language = Language.ENG,
                ),
                DiscoverPageMetaDescriptionJob(
                    query = "beeswax candles",
                    country = Country.CAN,
                    language = Language.ENG,
                ),
            )
    }

    @Test
    fun `task publishes the same query separately per locale`() {
        dataProviderTester.insertIntoDynamo(
            popularQueryDynamoProvider,
            mapOf(
                USA_LOCALE to 1 to PopularQuery("Candles"),
                GBR_LOCALE to 1 to PopularQuery("Candles"),
                CAN_LOCALE to 1 to PopularQuery("Candles"),
            ),
        )

        taskRunner.runTask<DiscoverPageMetaDescriptionTask>()

        assertThat(jobPublisher.publishedJobs<DiscoverPageMetaDescriptionJob>())
            .containsExactly(
                DiscoverPageMetaDescriptionJob(
                    query = "candles",
                    country = Country.USA,
                    language = Language.ENG,
                ),
                DiscoverPageMetaDescriptionJob(
                    query = "candles",
                    country = Country.GBR,
                    language = Language.ENG,
                ),
                DiscoverPageMetaDescriptionJob(
                    query = "candles",
                    country = Country.CAN,
                    language = Language.ENG,
                ),
            )
    }

    @Test
    fun `job handler adds the generated meta description without dropping existing content`() {
        givenExistingContent(
            content = DiscoverPageAiContent(
                gptModel = EXISTING_GPT_MODEL,
                subCopyAiText = "Existing sub copy.",
            ),
        )
        portkeyClient.nextLegacyChatContent = """{"metaDescription": "$GENERATED_META_DESCRIPTION"}"""

        jobPublisher.publish(JOB)
        jobPublisher.processJobsOfType<DiscoverPageMetaDescriptionJob>()

        with(discoverPageAiContentProvider.getContent(USA_LOCALE, QUERY)!!) {
            assertThat(metaDescriptionAiText).isEqualTo(GENERATED_META_DESCRIPTION)
            assertThat(subCopyAiText).isEqualTo("Existing sub copy.")
            assertThat(gptModel).isEqualTo(EXISTING_GPT_MODEL)
        }

        with(portkeyClient.chatCompletionRequests.last()) {
            assertThat(applicationName).isEqualTo("gpt-discover-page-meta-description")
            assertThat(model).isEqualTo(REQUESTED_GPT_MODEL)
            assertThat(messages.last().content).contains("""query: "$QUERY"""")
            assertThat(messages.last().content).doesNotContain("country:")
        }
    }

    @Test
    fun `job handler persists a meta description even when it exceeds the prompt length guidance`() {
        val longMetaDescription = "wholesale candles ".repeat(10).trim()
        givenExistingContent(content = DiscoverPageAiContent(gptModel = EXISTING_GPT_MODEL))
        portkeyClient.nextLegacyChatContent = """{"metaDescription": "$longMetaDescription"}"""

        jobPublisher.publish(JOB)
        jobPublisher.processJobsOfType<DiscoverPageMetaDescriptionJob>()

        assertThat(discoverPageAiContentProvider.getContent(USA_LOCALE, QUERY)!!.metaDescriptionAiText)
            .isEqualTo(longMetaDescription)
    }

    @Test
    fun `job handler skips a query that already has a meta description`() {
        givenExistingContent(
            content = DiscoverPageAiContent(
                gptModel = EXISTING_GPT_MODEL,
                metaDescriptionAiText = "Existing meta description.",
            ),
        )

        jobPublisher.publish(JOB)
        jobPublisher.processJobsOfType<DiscoverPageMetaDescriptionJob>()

        assertThat(portkeyClient.chatCompletionRequests).isEmpty()
    }

    private fun givenExistingContent(
        content: DiscoverPageAiContent,
        query: String = QUERY,
        localeKey: LocaleKey = USA_LOCALE,
    ) {
        dataProviderTester.insertIntoDynamo(
            discoverPageAiContentProvider,
            mapOf(DiscoverPageKey(localeKey, query) to content),
        )
    }
}
