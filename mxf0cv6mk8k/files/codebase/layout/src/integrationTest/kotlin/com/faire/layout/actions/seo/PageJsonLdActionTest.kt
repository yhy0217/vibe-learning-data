package com.faire.layout.actions.seo

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.FORWARDED_PATH_HEADER
import com.faire.core.session.useragent.UserAgent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.seo.AeoArticleSchemaResponse
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.AnonymousUserTester
import com.faire.scenario.TestScenarioRunner
import com.faire.seo.providers.content_modules.ContentModuleProvidersTestHelper
import com.faire.seo.support.CoreSeoSettings.ENABLE_HUB_ARTICLE_JSON_LD_261208
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val URL_IDENTIFIER = "/home-decor/bath/candle-colors"
private const val ENGLISH_LOCALE = "en-us"
private const val CATEGORY = "Home decor"
private const val H1 = "How to choose candle colors"
private const val META_DESCRIPTION = "Discover which candle colors sell best and how to curate a palette for your shop."
private const val MALFORMED_METADATA_BLOB = "not json"
private const val METADATA_LOAD_FAILURE_MESSAGE =
    "Failed to load article metadata for urlIdentifier=$URL_IDENTIFIER, localeKey=en (fallback en-us)"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class PageJsonLdActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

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
        ContentModuleProvidersTestHelper.createArticleMetadataTable(faireDynamoDBClient)
        ContentModuleProvidersTestHelper.createAeoModulesForCategoryPagesTable(faireDynamoDBClient)
    }

    @Test
    fun `returns the Article JSON-LD for a robot request`() {
        seedArticleMetadata()

        val schema = parseSchema(getArticleSchemaAsRobot())

        with(schema) {
            assertThat(get("@context").asString).isEqualTo("https://schema.org")
            assertThat(getAsJsonArray("@type").map { it.asString }).containsExactly("Article")
            assertThat(get("headline").asString).isEqualTo(H1)
            assertThat(get("description").asString).isEqualTo(META_DESCRIPTION)
            assertThat(get("datePublished").asString).isEqualTo("2025-01-16")
            assertThat(get("articleSection").asString).isEqualTo(CATEGORY)
            assertThat(get("inLanguage").asString).isEqualTo("en-US")
            assertThat(get("mainEntityOfPage").asString)
                .isEqualTo("https://www.faire.com/hub/home-decor/bath/candle-colors")
            assertThat(getAsJsonObject("author").get("url").asString).isEqualTo("https://www.faire.com")
        }
    }

    @Test
    fun `returns the Article JSON-LD for a Faire worker who is not a robot`() {
        seedArticleMetadata()

        val response = adminUserTesterFactory.create().getAeoArticleSchema(URL_IDENTIFIER)

        assertThat(parseSchema(response).get("headline").asString).isEqualTo(H1)
    }

    @Test
    fun `returns an empty response for a logged-out request that is not a robot`() {
        seedArticleMetadata()

        val response = anonymousUserTester.getAeoArticleSchema(URL_IDENTIFIER)

        assertThat(response.articleSchema).isNull()
    }

    @Test
    fun `returns an empty response for a robot request when the toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_HUB_ARTICLE_JSON_LD_261208, false)
        seedArticleMetadata()

        val response = getArticleSchemaAsRobot()

        assertThat(response.articleSchema).isNull()
    }

    @Test
    fun `logs and returns an empty response when the article metadata cannot be parsed`() {
        seedArticleMetadata(metadata = MALFORMED_METADATA_BLOB)

        val response = getArticleSchemaAsRobot()

        assertThat(response.articleSchema).isNull()
        assertThat(TestErrorAppender.takeEntries().single().message).isEqualTo(METADATA_LOAD_FAILURE_MESSAGE)
    }

    @Test
    fun `tags the schema as en-US when a non-English request falls back to English content`() {
        seedArticleMetadata()

        val schema = parseSchema(getArticleSchemaAsRobot(headers = mapOf(FORWARDED_PATH_HEADER to "/fr")))

        with(schema) {
            assertThat(get("inLanguage").asString).isEqualTo("en-US")
            assertThat(get("headline").asString).isEqualTo(H1)
            assertThat(get("articleSection").asString).isEqualTo(CATEGORY)
            assertThat(get("mainEntityOfPage").asString)
                .isEqualTo("https://www.faire.com/fr/hub/home-decor/bath/candle-colors")
        }
    }

    @Test
    fun `rejects a blank urlIdentifier`() {
        assertThatThrownBy {
            anonymousUserTester.getAeoArticleSchema(" ")
        }.isBadRequest("urlIdentifier must not be blank")
    }

    @Test
    fun `rejects a urlIdentifier that is not slash-prefixed`() {
        assertThatThrownBy {
            anonymousUserTester.getAeoArticleSchema(URL_IDENTIFIER.removePrefix("/"))
        }.isBadRequest("urlIdentifier must start with '/'")
    }

    private fun getArticleSchemaAsRobot(headers: Map<String, String>? = null): AeoArticleSchemaResponse {
        return anonymousUserTester.withRequestInformationOverride(
            headers = headers,
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getAeoArticleSchema(URL_IDENTIFIER)
        }
    }

    private fun parseSchema(response: AeoArticleSchemaResponse): JsonObject {
        return JsonParser.parseString(response.articleSchema!!).asJsonObject
    }

    private fun seedArticleMetadata(
        metadata: String = """
            {
              "urlIdentifier": "$URL_IDENTIFIER",
              "title": "Candle Colors",
              "publishedDate": 1737033600,
              "category": "$CATEGORY",
              "h1": "$H1",
              "h2": "A wholesale buyer's guide to candle colors",
              "metaTitle": "Candle Colors: A Wholesale Buyer's Guide | Faire",
              "metaDescription": "$META_DESCRIPTION"
            }
        """.trimIndent(),
    ) {
        ContentModuleProvidersTestHelper.putArticleMetadata(
            client = faireDynamoDBClient,
            urlIdentifier = URL_IDENTIFIER,
            locale = ENGLISH_LOCALE,
            articleId = "art_candle_colors",
            metadata = metadata,
        )
    }
}
