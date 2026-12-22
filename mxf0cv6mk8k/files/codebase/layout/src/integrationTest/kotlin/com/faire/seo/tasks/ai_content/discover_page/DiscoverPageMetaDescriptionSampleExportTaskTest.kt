package com.faire.seo.tasks.ai_content.discover_page

import com.faire.address.Country
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.data.provider.DataProviderTester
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
private const val GENERATED_META_DESCRIPTION = "Shop wholesale candles and more for your store on Faire."
private val USA_LOCALE = LocaleKey(Country.USA, Language.ENG)
private val GBR_LOCALE = LocaleKey(Country.GBR, Language.ENG)
private val CAN_LOCALE = LocaleKey(Country.CAN, Language.ENG)

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageMetaDescriptionSampleExportTaskTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var portkeyClient: FakePortkeyClient

    @Inject
    private lateinit var discoverPageAiContentProvider: DiscoverPageAiContentProvider

    @Inject
    private lateinit var popularQueryDynamoProvider: PopularQueryDynamoProvider

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: Env

    @BeforeEach
    fun setUp() {
        portkeyClient.reset()
    }

    @Test
    fun `sample export task uploads csv with prompts and generated meta without writing dynamo`() {
        dataProviderTester.insertIntoDynamo(
            discoverPageAiContentProvider,
            mapOf(
                DiscoverPageKey(USA_LOCALE, QUERY) to DiscoverPageAiContent(
                    gptModel = "gpt-4o-mini",
                    metaDescriptionAiText = "Existing meta description.",
                ),
            ),
        )
        dataProviderTester.insertIntoDynamo(
            popularQueryDynamoProvider,
            mapOf(
                USA_LOCALE to 1 to PopularQuery("Candle"),
                GBR_LOCALE to 1 to PopularQuery("Tea-Lights"),
                CAN_LOCALE to 1 to PopularQuery("Soy-Candles"),
            ),
        )
        portkeyClient.nextLegacyChatContent = """{"metaDescription": "$GENERATED_META_DESCRIPTION"}"""

        taskRunner.runTask<DiscoverPageMetaDescriptionSampleExportTask>()

        val csv = readLatestSampleExportFromS3()
        assertThat(csv).contains(
            """"query","locale","related_search_queries","system_prompt","user_prompt","generated_meta_description","error"""",
            """"$QUERY","ENG_USA"""",
            """"tea lights","ENG_GBR"""",
            """"soy candles","ENG_CAN"""",
            GENERATED_META_DESCRIPTION,
        )
        assertThat(discoverPageAiContentProvider.getContent(USA_LOCALE, QUERY)!!.metaDescriptionAiText)
            .isEqualTo("Existing meta description.")
        assertThat(portkeyClient.chatCompletionRequests).hasSize(3)
    }

    private fun readLatestSampleExportFromS3(): String {
        val bucketName = S3Buckets.getTempEngineeringBucket(env)
        val objectKey = s3Client.listObjects(
            bucketName,
            DiscoverPageMetaDescriptionSampleExportTask.S3_KEY_PREFIX,
        ).objectSummaries
            .maxByOrNull { it.key }
            ?.key
            ?: error("Expected sample export object in S3")
        return s3Client.readFile(bucketName, objectKey) {
            it.bufferedReader().readText()
        } ?: error("Expected sample export content in S3")
    }
}
