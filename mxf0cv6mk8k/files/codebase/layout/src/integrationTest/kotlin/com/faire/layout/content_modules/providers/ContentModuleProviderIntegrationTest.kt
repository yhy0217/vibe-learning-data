package com.faire.layout.content_modules.providers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.localization.LocaleKey
import com.faire.scenario.TestScenarioRunner
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ARTICLE_METADATA_TABLE = "layout.article_metadata"
private const val AEO_MODULES_FOR_ARTICLES_TABLE = "layout.aeo_modules_for_articles"
private const val AEO_MODULES_FOR_CATEGORY_PAGES_TABLE = "layout.aeo_modules_for_category_pages"

/**
 * End-to-end smoke test for [ContentModuleProvider]'s image-resolution path.
 *
 * The companion `ContentModuleProviderTest` in `src/componentTest` covers the algorithm in detail
 * with a mock [com.faire.category.CategoryTreeService]. This test boots the full layout app via
 * [TestLayoutAppModule] so the real [com.faire.category.CategoryTreeService] (the same one the
 * deployed layout service uses) is bound, proving urlId-based article-to-category resolution
 * works end-to-end.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class ContentModuleProviderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var contentModuleProvider: ContentModuleProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        faireDynamoDBClient.createTable(
            tableName = ARTICLE_METADATA_TABLE,
            key = DynamoDBKeySchema(
                partitionKeyName = "url_identifier",
                sortKeyName = "locale",
                sortKeyType = DynamoDBSortKeyType.STRING,
            ),
        )
        faireDynamoDBClient.createTable(
            tableName = AEO_MODULES_FOR_ARTICLES_TABLE,
            key = DynamoDBKeySchema(
                partitionKeyName = "article_id",
                sortKeyName = "module_id",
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
    fun `getArticleByUrlIdentifierAndLocale resolves article image through real CategoryTreeService`() {
        // Seed a C2 under the default tree's 'home_living' C1 with a controlled urlId, then verify
        // a hub URL whose segments match the urlIds resolves to that C2's image.
        val expectedImage = testSetupHelper.createImage()
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "home_living|integration_smoke_c2",
            urlId = "integration-smoke-c2",
            englishDisplayName = "Integration Smoke C2",
            parentNodePathIdentifier = "home_living",
            treeLevel = 2,
            images = setOf(expectedImage),
            // LayoutFaireCategoryTreeProvider only surfaces nodes that have a localized-data row
            // for the requested locale.
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )

        val articleId = "art_int_smoke"
        val urlIdentifier = "/home-decor/integration-smoke-c2/some-slug"
        faireDynamoDBClient.putItem(
            tableName = ARTICLE_METADATA_TABLE,
            key = DynamoDBKey(
                partition = "url_identifier" to urlIdentifier,
                sort = "locale" to "en-us",
            ),
            attributes = mapOf(
                "article_id" to articleId,
                "metadata" to """
                {
                  "urlIdentifier": "$urlIdentifier",
                  "title": "Title",
                  "publishedDate": 1737033600,
                  "category": "home_living",
                  "h1": "h1",
                  "h2": "h2",
                  "metaTitle": "metaTitle",
                  "metaDescription": "metaDescription"
                }
                """.trimIndent(),
            ),
        )
        faireDynamoDBClient.putItem(
            tableName = AEO_MODULES_FOR_ARTICLES_TABLE,
            key = DynamoDBKey(
                partition = "article_id" to articleId,
                sort = "module_id" to "mod_1",
            ),
            attributes = mapOf(
                "content" to "Body markdown",
                "ordering" to 1L,
            ),
        )

        val article = contentModuleProvider.getArticleByUrlIdentifierAndLocale(
            urlIdentifier,
            LocaleKey.ENGLISH,
        )

        assertThat(article).isNotNull()
        assertThat(article?.metadata?.image).isEqualTo(expectedImage)
    }
}
