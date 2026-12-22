package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.LocalizedCategoryExamplesService
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.LocalizedCategoryExamplesService.LocalizedExampleKey
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.LocalizedCategoryExamplesService.LocalizedExampleProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.localization.LocaleKey
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class LocalizedCategoryExamplesServiceIntegrationTest {
    @MiskTestModule
    private val module = Modules.combine(TestCatalogsAppModule, TestDescriptionRecommendationModule)

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var localizedCategoryExamplesService: LocalizedCategoryExamplesService

    @Test
    fun `returns examples seeded for the requested (category, locale)`() {
        val frenchExample = LocalizedExampleProduct(
            token = "token_fr",
            name = "French name",
            description = "English description",
            originalLocalizedDescription = "Description française",
        )
        val germanExample = LocalizedExampleProduct(
            token = "token_de",
            name = "German name",
            description = "German description",
            originalLocalizedDescription = null,
        )
        dataProviderTester.insertIntoDynamo(
            localizedCategoryExamplesService,
            mapOf(
                LocalizedExampleKey("pots", "fr-FR") to listOf(frenchExample),
                LocalizedExampleKey("pots", "de-DE") to listOf(germanExample),
            ),
        )

        assertThat(localizedCategoryExamplesService.findExampleProducts("pots", LocaleKey.FRENCH)).containsExactly(frenchExample)
        assertThat(localizedCategoryExamplesService.findExampleProducts("pots", LocaleKey.GERMAN)).containsExactly(germanExample)
    }

    @Test
    fun `returns empty when (category, locale) has no entries`() {
        assertThat(localizedCategoryExamplesService.findExampleProducts("pans", LocaleKey.FRENCH)).isEmpty()
    }

    @Test
    fun `prefers the deepest category in the path that has examples`() {
        val potsExample = frenchExample("pots")
        val ceramicPotsExample = frenchExample("ceramic_pots")
        dataProviderTester.insertIntoDynamo(
            localizedCategoryExamplesService,
            mapOf(
                LocalizedExampleKey("Pots", "fr-FR") to listOf(potsExample),
                LocalizedExampleKey("Ceramic Pots", "fr-FR") to listOf(ceramicPotsExample),
            ),
        )

        val examples = localizedCategoryExamplesService.findExampleProductsWithFallback(
            categoryNames = listOf("Home", "Garden", "Pots", "Ceramic Pots"),
            localeKey = LocaleKey.FRENCH,
            minimumCount = 1,
        )

        assertThat(examples).containsExactly(ceramicPotsExample)
    }

    @Test
    fun `falls back to the nearest ancestor when the leaf category has no examples`() {
        val potsExample = frenchExample("pots")
        dataProviderTester.insertIntoDynamo(
            localizedCategoryExamplesService,
            mapOf(LocalizedExampleKey("Pots", "fr-FR") to listOf(potsExample)),
        )

        val examples = localizedCategoryExamplesService.findExampleProductsWithFallback(
            categoryNames = listOf("Home", "Garden", "Pots", "Ceramic Pots"),
            localeKey = LocaleKey.FRENCH,
            minimumCount = 1,
        )

        assertThat(examples).containsExactly(potsExample)
    }

    @Test
    fun `skips ancestors that have fewer examples than the minimum`() {
        val gardenExamples = listOf(frenchExample("garden_one"), frenchExample("garden_two"))
        dataProviderTester.insertIntoDynamo(
            localizedCategoryExamplesService,
            mapOf(
                LocalizedExampleKey("Pots", "fr-FR") to listOf(frenchExample("pots")),
                LocalizedExampleKey("Garden", "fr-FR") to gardenExamples,
            ),
        )

        val examples = localizedCategoryExamplesService.findExampleProductsWithFallback(
            categoryNames = listOf("Home", "Garden", "Pots", "Ceramic Pots"),
            localeKey = LocaleKey.FRENCH,
            minimumCount = 2,
        )

        assertThat(examples).containsExactlyElementsOf(gardenExamples)
    }

    @Test
    fun `falls back to locale generic examples when no category in the path has examples`() {
        val examples = localizedCategoryExamplesService.findExampleProductsWithFallback(
            categoryNames = listOf("Home", "Garden", "Pots", "Ceramic Pots"),
            localeKey = LocaleKey.FRENCH,
            minimumCount = 1,
        )

        assertThat(examples).isNotEmpty()
        assertThat(examples).allSatisfy { assertThat(it.token).isEqualTo("fallback") }
    }

    @Test
    fun `ignores examples that have no original localized description`() {
        dataProviderTester.insertIntoDynamo(
            localizedCategoryExamplesService,
            mapOf(
                LocalizedExampleKey("Ceramic Pots", "fr-FR") to listOf(
                    LocalizedExampleProduct(
                        token = "token_no_localized",
                        name = "name",
                        description = "English description",
                        originalLocalizedDescription = null,
                    ),
                ),
                LocalizedExampleKey("Pots", "fr-FR") to listOf(frenchExample("pots")),
            ),
        )

        val examples = localizedCategoryExamplesService.findExampleProductsWithFallback(
            categoryNames = listOf("Home", "Garden", "Pots", "Ceramic Pots"),
            localeKey = LocaleKey.FRENCH,
            minimumCount = 1,
        )

        assertThat(examples.map { it.token }).containsExactly("pots")
    }

    private fun frenchExample(token: String): LocalizedExampleProduct = LocalizedExampleProduct(
        token = token,
        name = "name_$token",
        description = "English description for $token",
        originalLocalizedDescription = "Description française pour $token",
    )
}
