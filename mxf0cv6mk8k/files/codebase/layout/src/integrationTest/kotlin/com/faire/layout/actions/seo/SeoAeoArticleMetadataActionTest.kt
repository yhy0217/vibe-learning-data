package com.faire.layout.actions.seo

import com.faire.api.BadRequestException
import com.faire.api.NotFoundException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.useragent.UserAgent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.AnonymousUserTester
import com.faire.localization.LocaleKey
import com.faire.scenario.TestScenarioRunner
import com.faire.seo.support.CoreSeoSettings.HREF_LANGS_LOCALES
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ARTICLE_METADATA_TABLE = "layout.article_metadata"
private const val AEO_MODULES_FOR_CATEGORY_PAGES_TABLE = "layout.aeo_modules_for_category_pages"

private const val URL_IDENTIFIER = "/home-decor/candle-colors"
private const val EXPECTED_CANONICAL_URL = "https://www.faire.com/hub/home-decor/candle-colors"
private const val META_TITLE = "Candle Colors: A Wholesale Buyer's Guide | Faire"
private const val META_DESCRIPTION = "Discover which candle colors sell best and how to curate a palette for your shop."

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoAeoArticleMetadataActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        anonymousUserTester = anonymousUserTesterFactory.create()
        faireDynamoDBClient.createTable(
            tableName = ARTICLE_METADATA_TABLE,
            key = DynamoDBKeySchema(
                partitionKeyName = "url_identifier",
                sortKeyName = "locale",
                sortKeyType = DynamoDBSortKeyType.STRING,
            ),
        )
        faireDynamoDBClient.createTable(
            tableName = AEO_MODULES_FOR_CATEGORY_PAGES_TABLE,
            key = DynamoDBKeySchema(
                partitionKeyName = "category_path_identifier",
                sortKeyName = "module_id",
                sortKeyType = DynamoDBSortKeyType.STRING,
            ),
        )
    }

    @Test
    fun `throws NotFoundException when no article matches urlIdentifier and locale`() {
        assertThatThrownBy {
            anonymousUserTester.getAeoArticleMetaData(URL_IDENTIFIER)
        }
            .isInstanceOf(NotFoundException::class.java)
            .hasMessageContaining(URL_IDENTIFIER)
    }

    @Test
    fun `rejects urlIdentifier that is not slash-prefixed`() {
        assertThatThrownBy {
            anonymousUserTester.getAeoArticleMetaData(URL_IDENTIFIER.removePrefix("/"))
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("urlIdentifier must start with '/'")
    }

    @Test
    fun `returns SEO metadata sourced from the article with hub canonical url`() {
        seedArticleMetadata()

        val response = anonymousUserTester.getAeoArticleMetaData(URL_IDENTIFIER)

        assertThat(response.title).isEqualTo(META_TITLE)
        assertThat(response.description).isEqualTo(META_DESCRIPTION)
        assertThat(response.alternate?.canonical).isEqualTo(EXPECTED_CANONICAL_URL)
        // hreflangs are only generated for robot sessions; an anonymous visitor gets none.
        assertThat(response.alternate?.languages).isEmpty()
        assertThat(response.openGraphMetaData?.title).isEqualTo(META_TITLE)
        assertThat(response.openGraphMetaData?.description).isEqualTo(META_DESCRIPTION)
        assertThat(response.openGraphMetaData?.type).isEqualTo("article")
        assertThat(response.openGraphMetaData?.url).isEqualTo(EXPECTED_CANONICAL_URL)
        assertThat(response.robotMetaTag?.index).isTrue()
        assertThat(response.robotMetaTag?.follow).isTrue()
    }

    @Test
    fun `returns localized hreflangs for a robot session`() {
        settingsMutator.writeSingleValue(HREF_LANGS_LOCALES, setOf(LocaleKey.FRENCH, LocaleKey.ENGLISH_GB))
        seedArticleMetadata()

        val response = anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getAeoArticleMetaData(URL_IDENTIFIER)
        }

        assertThat(response.alternate?.canonical).isEqualTo(EXPECTED_CANONICAL_URL)
        assertThat(response.alternate?.languages).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "x-default" to EXPECTED_CANONICAL_URL,
                "fr" to "https://www.faire.com/fr/hub/home-decor/candle-colors",
                "en-gb" to "https://www.faire.com/en-gb/hub/home-decor/candle-colors",
            ),
        )
    }

    private fun seedArticleMetadata() {
        faireDynamoDBClient.putItem(
            tableName = ARTICLE_METADATA_TABLE,
            key = DynamoDBKey(
                partition = "url_identifier" to URL_IDENTIFIER,
                sort = "locale" to "en-us",
            ),
            attributes = mapOf(
                "article_id" to "art_candle_colors",
                "metadata" to """
                {
                  "urlIdentifier": "$URL_IDENTIFIER",
                  "title": "Candle Colors",
                  "publishedDate": 1737033600,
                  "category": "home_living",
                  "h1": "Candle Colors",
                  "h2": "Choosing the right hues",
                  "metaTitle": "$META_TITLE",
                  "metaDescription": "$META_DESCRIPTION"
                }
                """.trimIndent(),
            ),
        )
    }
}
