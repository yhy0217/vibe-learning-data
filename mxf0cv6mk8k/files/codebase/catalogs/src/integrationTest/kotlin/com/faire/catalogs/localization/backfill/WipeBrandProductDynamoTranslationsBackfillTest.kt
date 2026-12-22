package com.faire.catalogs.localization.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableField.PRODUCTS__DESCRIPTION
import com.faire.localization.LocalizableField.PRODUCTS__NAME
import com.faire.localization.LocalizableField.PRODUCTS__SHORT_DESCRIPTION
import com.faire.localization.LocalizableStringId
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.translator.client.FakeTranslatorClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class WipeBrandProductDynamoTranslationsBackfillTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    @Test
    fun `deletes name, description and short description string ids for the brand's products only`() {
        val brand = brandBuilderProvider.get().build()
        val product = buildProduct(brand)
        val otherBrandProduct = buildProduct(brandBuilderProvider.get().build())
        translatorClient.clear()

        backfila.createWetRun<WipeBrandProductDynamoTranslationsBackfill>(
            parameters = WipeBrandProductDynamoTranslationsBackfill.Parameters(brandToken = brand.token.id),
        ).execute()

        val expectedStringIds = stringIdsFor(product)
        assertThat(expectedStringIds).hasSize(3)
        assertThat(deletedStringIds()).containsExactlyInAnyOrderElementsOf(expectedStringIds)
        assertThat(deletedStringIds()).doesNotContainAnyElementsOf(stringIdsFor(otherBrandProduct))
    }

    @Test
    fun `dry run does not delete`() {
        val brand = brandBuilderProvider.get().build()
        buildProduct(brand)
        translatorClient.clear()

        backfila.createDryRun<WipeBrandProductDynamoTranslationsBackfill>(
            parameters = WipeBrandProductDynamoTranslationsBackfill.Parameters(brandToken = brand.token.id),
        ).execute()

        assertThat(deletedStringIds()).isEmpty()
    }

    private fun buildProduct(brand: BrandEvent): Token<PRODUCT> {
        return productBuilderProvider.get()
            .setName("Gingerbread house")
            .setDescription("A pink gingerbread house")
            .setShortDescription("Gingerbread house")
            .build(brand)
            .token!!
            .toToken()
    }

    private fun stringIdsFor(productToken: Token<PRODUCT>): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val rootEntityId = product.rootEntityToken().id
            listOfNotNull(
                product.nameLocalizableStringId?.let { LocalizableStringId(rootEntityId, PRODUCTS__NAME, it.value) },
                product.descriptionLocalizableStringId?.let {
                    LocalizableStringId(rootEntityId, PRODUCTS__DESCRIPTION, it.value)
                },
                product.shortDescriptionLocalizableStringId?.let {
                    LocalizableStringId(rootEntityId, PRODUCTS__SHORT_DESCRIPTION, it.value)
                },
            ).map { it.toString() }
        }
    }

    private fun deletedStringIds(): List<String> =
        translatorClient.deleteTranslationsProtoRequests.flatMap { it.requestItems }.map { it.localizableStringId!! }
}
