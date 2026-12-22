package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.createTestCategoryInfo
import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.BrandView
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.CategoryInfo
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerator
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.LocalizedCategoryExamplesService
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.ProductView
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.env.Env.Companion.DEVELOPMENT
import com.faire.core.env.Env.Companion.TOOLS
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flare.proto.client.FlareS2SServiceClient
import com.faire.flare.s2s.FakeFlareS2SServiceClient
import com.faire.localization.LocaleKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.faire.vendor.portkey.FakePortkeyClient
import com.google.gson.Gson
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val LOCALIZED_EXAMPLES_TABLE_NAME = "catalogs.top_example_product_name_descriptions_all_locales"
private const val LEAF_CATEGORY = "Leaf Category"
private const val REVISED_DESCRIPTION = "Revised product description"
private const val INITIAL_DESCRIPTION = "Initial generated description"
private const val LOCALIZED_DESCRIPTION = "Description localisee"

private const val REVISER_JSON_RESPONSE = """{"regenerated_ai_recommended_content": "$REVISED_DESCRIPTION"}"""

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DescriptionRecommendationGeneratorTest {
    @MiskTestModule
    private val module = Modules.combine(
        Modules.override(TestCatalogsAppModule).with(TestDescriptionRecommendationFlareModule),
        TestDescriptionRecommendationModule,
    )

    @Inject
    private lateinit var generator: DescriptionRecommendationGenerator

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var dynamoDBClient: FaireDynamoDBClient

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var flareS2SServiceClient: FlareS2SServiceClient

    @Inject
    private lateinit var localizedCategoryExamplesService: LocalizedCategoryExamplesService

    @Inject
    private lateinit var portkeyClient: FakePortkeyClient

    private val fakeFlareS2SServiceClient: FakeFlareS2SServiceClient
        get() = flareS2SServiceClient as FakeFlareS2SServiceClient

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTable(
            tableName = LOCALIZED_EXAMPLES_TABLE_NAME,
            key = DynamoDBKeySchema(
                partitionKeyName = "category_name",
                sortKeyName = "locale",
                sortKeyType = DynamoDBSortKeyType.STRING,
            ),
        )
        localizedCategoryExamplesService.invalidateAll()
        env.name = TOOLS
    }

    @Test
    fun `returns Generated when AI pipeline produces a description`() {
        seedExampleProducts(LEAF_CATEGORY)
        portkeyClient.nextLegacyChatContent = REVISER_JSON_RESPONSE

        val productView = buildProductView()
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.Generated(
                localizedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                    englishCanonicalDescription = REVISED_DESCRIPTION,
                ),
                englishDescription = REVISED_DESCRIPTION,
            ),
        )
    }

    @Test
    fun `returns Generated using fallback examples when category examples are not seeded`() {
        portkeyClient.nextLegacyChatContent = REVISER_JSON_RESPONSE

        val productView = buildProductView()
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.Generated(
                localizedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                    englishCanonicalDescription = REVISED_DESCRIPTION,
                ),
                englishDescription = REVISED_DESCRIPTION,
            ),
        )
    }

    @Test
    fun `returns FormatCheckFailed when generated description fails the format check`() {
        seedExampleProducts(LEAF_CATEGORY)

        val productView = buildProductView()
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = FakeSagemakerRecommendationFormatCheckEndpoint.BAD_RECOMMENDATION,
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(DescriptionRecommendationGenerator.Result.FormatCheckFailed)
    }

    @Test
    fun `returns DetectedLanguageMismatch when Flare detected language differs from product locale language`() {
        seedExampleProducts(LEAF_CATEGORY)

        val productView = buildProductView()
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
            detectedLanguages = mapOf("fr" to 0.99),
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.DetectedLanguageMismatch(
                detectedLanguages = mapOf("fr" to 0.99),
                expectedLanguage = "en",
            ),
        )
    }

    @Test
    fun `returns Generated when Flare returns no detected languages`() {
        seedExampleProducts(LEAF_CATEGORY)
        portkeyClient.nextLegacyChatContent = REVISER_JSON_RESPONSE

        val productView = buildProductView()
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
            detectedLanguages = mapOf(),
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.Generated(
                localizedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                    englishCanonicalDescription = REVISED_DESCRIPTION,
                ),
                englishDescription = REVISED_DESCRIPTION,
            ),
        )
    }

    @Test
    fun `returns Generated when product locale language is among multiple detected languages`() {
        seedExampleProducts(LEAF_CATEGORY)
        portkeyClient.nextLegacyChatContent = REVISER_JSON_RESPONSE

        val productView = buildProductView(localeKey = LocaleKey.ENGLISH)
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
            detectedLanguages = mapOf("fr" to 0.6, "en" to 0.4),
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.Generated(
                localizedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                    englishCanonicalDescription = REVISED_DESCRIPTION,
                ),
                englishDescription = REVISED_DESCRIPTION,
            ),
        )
    }

    @Test
    fun `returns Generated when Flare detected language matches product locale language case-insensitively`() {
        seedExampleProducts(LEAF_CATEGORY)
        portkeyClient.nextLegacyChatContent = REVISER_JSON_RESPONSE

        val productView = buildProductView()
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
            detectedLanguages = mapOf("EN" to 0.99),
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.Generated(
                localizedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                    englishCanonicalDescription = REVISED_DESCRIPTION,
                ),
                englishDescription = REVISED_DESCRIPTION,
            ),
        )
    }

    @Test
    fun `returns InitialGenerationFailed when Flare generation returns an error response`() {
        seedExampleProducts(LEAF_CATEGORY)

        val productView = buildProductView()
        fakeFlareS2SServiceClient.stubGenerationError(productToken = productView.token)

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(DescriptionRecommendationGenerator.Result.InitialGenerationFailed)
    }

    @Test
    fun `skips refinement steps and returns initial description when Sagemaker is not supported`() {
        seedExampleProducts(LEAF_CATEGORY)
        env.name = DEVELOPMENT

        val productView = buildProductView()
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.Generated(
                localizedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                    englishCanonicalDescription = INITIAL_DESCRIPTION,
                ),
                englishDescription = INITIAL_DESCRIPTION,
            ),
        )
    }

    @Test
    fun `returns Generated with fallback examples when no localized example exists for non-English locale`() {
        seedExampleProducts(LEAF_CATEGORY)
        portkeyClient.nextLegacyChatContent = REVISER_JSON_RESPONSE

        val productView = buildProductView(localeKey = LocaleKey.FRENCH)
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
            detectedLanguages = mapOf("fr" to 0.99),
        )
        fakeFlareS2SServiceClient.stubRelocalizationSuccess(
            productToken = productView.token,
            localizedDescription = LOCALIZED_DESCRIPTION,
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.Generated(
                localizedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                    englishCanonicalDescription = REVISED_DESCRIPTION,
                    localizedDescription = LOCALIZED_DESCRIPTION,
                ),
                englishDescription = REVISED_DESCRIPTION,
            ),
        )
    }

    @Test
    fun `returns Generated with fallback examples when fewer than 2 localized examples for relocalization`() {
        seedExampleProducts(LEAF_CATEGORY)
        seedLocalizedExampleProducts(
            categoryName = LEAF_CATEGORY,
            locale = LocaleKey.FRENCH.toFormatJsLocale(),
            count = 1,
        )
        portkeyClient.nextLegacyChatContent = REVISER_JSON_RESPONSE

        val productView = buildProductView(localeKey = LocaleKey.FRENCH)
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
            detectedLanguages = mapOf("fr" to 0.99),
        )
        fakeFlareS2SServiceClient.stubRelocalizationSuccess(
            productToken = productView.token,
            localizedDescription = LOCALIZED_DESCRIPTION,
        )

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(
            DescriptionRecommendationGenerator.Result.Generated(
                localizedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                    englishCanonicalDescription = REVISED_DESCRIPTION,
                    localizedDescription = LOCALIZED_DESCRIPTION,
                ),
                englishDescription = REVISED_DESCRIPTION,
            ),
        )
    }

    @Test
    fun `returns RelocalizationFailed when Flare relocalization returns an error response`() {
        seedExampleProducts(LEAF_CATEGORY)
        seedLocalizedExampleProducts(LEAF_CATEGORY, LocaleKey.FRENCH.toFormatJsLocale())
        portkeyClient.nextLegacyChatContent = REVISER_JSON_RESPONSE

        val productView = buildProductView(localeKey = LocaleKey.FRENCH)
        fakeFlareS2SServiceClient.stubGenerationSuccess(
            productToken = productView.token,
            generatedDescription = INITIAL_DESCRIPTION,
            detectedLanguages = mapOf("fr" to 0.99),
        )
        fakeFlareS2SServiceClient.stubRelocalizationError(productToken = productView.token)

        val result = generator.generate(productView)

        assertThat(result).isEqualTo(DescriptionRecommendationGenerator.Result.RelocalizationFailed)
    }

    private fun seedExampleProducts(categoryName: String) {
        seedLocalizedExampleProducts(categoryName, LocaleKey.DEFAULT_TRANSLATION_SOURCE_LOCALE.toFormatJsLocale())
    }

    private fun seedLocalizedExampleProducts(categoryName: String, locale: String, count: Int = 2) {
        val examples = (1..count).map { i ->
            mapOf(
                "token" to "p_localized_$i",
                "name" to "Localized $i",
                "description" to "Canonical $i",
                "original_localized_description" to "Localized $i description",
            )
        }
        dynamoDBClient.putItem(
            tableName = LOCALIZED_EXAMPLES_TABLE_NAME,
            key = DynamoDBKey("category_name" to categoryName, "locale" to locale),
            attributes = mapOf("products" to gson.toJson(examples)),
        )
    }

    private fun buildProductView(
        localeKey: LocaleKey = LocaleKey.ENGLISH,
        description: String = "Short.",
        brandDescription: String = "Brand desc",
    ): ProductView {
        val categories = C1ToLeafCategoryInfo.createTestCategoryInfo("C1", "C2", LEAF_CATEGORY)
        return ProductView(
            token = Token.generate<PRODUCT>(),
            name = "Some Product",
            description = description,
            brand = BrandView(
                token = Token.generate<BRAND>(),
                name = "Some Brand",
                description = brandDescription,
                categories = categories,
                isHandMade = false,
                isWomenOwned = false,
            ),
            attributes = mapOf(),
            images = listOf(),
            taxonomyType = Token.generate<TAXONOMY_TYPE>(),
            taxonomyTypeName = "Type",
            categoryInfo = CategoryInfo(categories = categories, taxonomyPathIdentifier = "path"),
            hasExistingDescriptionRecommendation = false,
            localeKey = localeKey,
        )
    }
}
