package com.faire.catalogs.bulk_products.column_definition_builders.post_activation

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductTypeLegacyNameMapper
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.ProductTypeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.TaxonomyType
import com.faire.settings.TestSettingsMementoModule
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.test.FaireTestRule
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private val joggers = taxonomyType(name = "Joggers - Men's")
private val raincoat = taxonomyType(name = "Raincoat - Women's")
private val fitnessShort = taxonomyType(name = "Fitness Short/Pant - Women's")

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductTypeColumnDefinitionBuilderComponentTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FakeMysqlModule,
            TestSettingsMementoModule,
            SeededLocaleKeyModule,
            TestStringTranslatorModule,
            object : KAbstractModule() {
                override fun configure() {
                    // Taxonomy lookups are the collaborator under test's only dependency, but its real
                    // implementation pulls in Redis/Dynamo-backed caching infrastructure that this test
                    // does not exercise (see BulkProductsValidationOnlyTemplateGeneratorTest for the same
                    // pattern).
                    val taxonomyLoader: BaseTaxonomyLoader = mockk(relaxed = true)
                    every { taxonomyLoader.getAllTypes() } returns listOf(joggers, raincoat, fitnessShort)
                    bind<BaseTaxonomyLoader>().toInstance(taxonomyLoader)

                    // Legacy name mapping is only consulted by matchValue(), which this test does not
                    // exercise, but its real implementation pulls in S3/Redis-backed infrastructure this
                    // test does not otherwise need.
                    val productTypeLegacyNameMapper: ProductTypeLegacyNameMapper = mockk(relaxed = true)
                    bind<ProductTypeLegacyNameMapper>()
                        .toProvider(Provider<ProductTypeLegacyNameMapper> { productTypeLegacyNameMapper })

                    // buildColumnDefinition() never calls bulkUploaderLocalizedStrings (only
                    // buildColumnDefinitionSheetValues does), but it is still eagerly field-injected on
                    // the base class; its real implementation pulls in currency/variation/pricing
                    // collaborators this test does not otherwise need.
                    bind<BulkUploaderLocalizedStrings>().toInstance(mockk(relaxed = true))
                }
            },
        )
        .build()

    @Inject
    private lateinit var productTypeColumnDefinitionBuilder: ProductTypeColumnDefinitionBuilder

    @Inject
    private lateinit var actionScope: ActionScope

    @Test
    fun `product type filter applies correctly`() {
        val columnDefinition = actionScope.create(LocaleKey.ENGLISH.seedMap()).inScope {
            productTypeColumnDefinitionBuilder.buildColumnDefinition(
                ProductColumnIdentifier.PRODUCT_TYPE,
                1, // Does not matter
                ExportColumnFilters(
                    setOf(joggers.token!!.toToken<TAXONOMY_TYPE>(), raincoat.token!!.toToken<TAXONOMY_TYPE>()),
                ),
            )
        }

        assertThat(columnDefinition.getPermissibleValues()!!.values).containsExactlyInAnyOrder(
            "Joggers - Men's",
            "Raincoat - Women's",
        )
    }
}

private fun taxonomyType(name: String): TaxonomyType {
    return TaxonomyType(
        token = Token.generate<TAXONOMY_TYPE>().id,
        name = name,
        cleanName = name,
    )
}
