package com.faire.catalogs.localization.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductInformation
import com.faire.settings.SettingsMutator
import com.faire.translator.WriteTranslationForLocaleRequest.WriteTranslationForLocaleRequestItem
import com.faire.translator.WriteTranslationForLocaleResponse.WriteTranslationForLocaleResponseItem
import com.faire.translator.client.FakeTranslatorClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogProductInformationUserTranslationsToDynamoBackfillTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427, false)
    }

    @Test
    fun `USER field content translation is written to Dynamo`() {
        buildProductWithInformation("Organic Cotton")

        backfila.createWetRun<CatalogProductInformationUserTranslationsToDynamoBackfill>().execute()

        val writes = writtenItems().filter { it.text == "Organic Cotton" }
        assertThat(writes).singleElement().satisfies({ item ->
            assertThat(LocaleKey.fromProto(item.locale!!)).isEqualTo(LocaleKey.ENGLISH)
            assertThat(TranslationSource.fromProto(item.source!!)).isEqualTo(TranslationSource.USER)
        })
    }

    @Test
    fun `re-run is idempotent`() {
        buildProductWithInformation("Organic Cotton")

        backfila.createWetRun<CatalogProductInformationUserTranslationsToDynamoBackfill>().execute()
        val firstStringIds = writtenItems().mapToSet { it.localizableStringId }
        assertThat(firstStringIds).isNotEmpty()

        translatorClient.clear()

        backfila.createWetRun<CatalogProductInformationUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems().mapToSet { it.localizableStringId }).isEqualTo(firstStringIds)
    }

    @Test
    fun `soft-deleted product is skipped`() {
        val product = buildProductWithInformation("Organic Cotton")
        brandUser.deleteProduct(product.token!!.toToken())
        translatorClient.clear()

        backfila.createWetRun<CatalogProductInformationUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isEmpty()
    }

    @Test
    fun `dry run does not write to Dynamo`() {
        buildProductWithInformation("Organic Cotton")

        backfila.createDryRun<CatalogProductInformationUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isEmpty()
    }

    @Test
    fun `stale version rejection does not fail the backfill`() {
        buildProductWithInformation("Organic Cotton")
        translatorClient.overrideNextWriteTranslationForLocaleStatus(
            WriteTranslationForLocaleResponseItem.Status.REJECTED_STALE_VERSION,
        )

        backfila.createWetRun<CatalogProductInformationUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isNotEmpty()
    }

    @Test
    fun `failed write fails the backfill`() {
        buildProductWithInformation("Organic Cotton")
        translatorClient.overrideNextWriteTranslationForLocaleStatus(
            WriteTranslationForLocaleResponseItem.Status.FAILED,
        )

        assertThatThrownBy {
            backfila.createWetRun<CatalogProductInformationUserTranslationsToDynamoBackfill>().execute()
        }.hasStackTraceContaining("DynamoDB backfill write failed")
    }

    private fun buildProductWithInformation(fieldContent: String): Product {
        val brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get().build(brand)

        // Product information is only persisted when present in the update mask, so attach it via an
        // explicit update rather than at create time.
        brandUser.updateProduct(
            product.copy(
                productInformation = listOf(
                    ProductInformation(
                        fieldName = ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS,
                        fieldContent = fieldContent,
                    ),
                ),
            ),
        )
        // Clear anything captured during product creation so assertions only see backfill writes.
        translatorClient.clear()
        return product
    }

    private fun writtenItems(): List<WriteTranslationForLocaleRequestItem> =
        translatorClient.writeTranslationForLocaleProtoRequests.flatMap { it.requestItems }
}
