package com.faire.catalogs.localization.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.deleteProduct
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
internal class CatalogProductUserTranslationsToDynamoBackfillTest {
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

    @BeforeEach
    fun setUp() {
        // Creating a product would otherwise dual-write the source-locale translation to Dynamo via
        // LocalizationUpdateListener, polluting the fake. Disabling the toggle ensures the only writes
        // observed in these tests come from the backfill under test.
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427, false)
    }

    @Test
    fun `USER source-locale translation is written to Dynamo`() {
        buildProductNamed("Test Product")

        backfila.createWetRun<CatalogProductUserTranslationsToDynamoBackfill>().execute()

        val nameWrites = writtenItems().filter { it.text == "Test Product" }
        assertThat(nameWrites).singleElement().satisfies({ item ->
            assertThat(LocaleKey.fromProto(item.locale!!)).isEqualTo(LocaleKey.ENGLISH)
            assertThat(TranslationSource.fromProto(item.source!!)).isEqualTo(TranslationSource.USER)
        })
    }

    @Test
    fun `re-run is idempotent`() {
        buildProductNamed("Test Product")

        backfila.createWetRun<CatalogProductUserTranslationsToDynamoBackfill>().execute()
        val firstStringIds = writtenItems().mapToSet { it.localizableStringId }
        assertThat(firstStringIds).isNotEmpty()

        translatorClient.clear()

        backfila.createWetRun<CatalogProductUserTranslationsToDynamoBackfill>().execute()
        val secondStringIds = writtenItems().mapToSet { it.localizableStringId }

        assertThat(secondStringIds).isEqualTo(firstStringIds)
    }

    @Test
    fun `soft-deleted product is skipped`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get().setName("Test Product").build(brand)
        brandUser.deleteProduct(product.token!!.toToken())
        translatorClient.clear()

        backfila.createWetRun<CatalogProductUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isEmpty()
    }

    @Test
    fun `dry run does not write to Dynamo`() {
        buildProductNamed("Test Product")

        backfila.createDryRun<CatalogProductUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isEmpty()
    }

    @Test
    fun `stale version rejection does not fail the backfill`() {
        buildProductNamed("Test Product")
        translatorClient.overrideNextWriteTranslationForLocaleStatus(
            WriteTranslationForLocaleResponseItem.Status.REJECTED_STALE_VERSION,
        )

        backfila.createWetRun<CatalogProductUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isNotEmpty()
    }

    @Test
    fun `failed write fails the backfill`() {
        buildProductNamed("Test Product")
        translatorClient.overrideNextWriteTranslationForLocaleStatus(
            WriteTranslationForLocaleResponseItem.Status.FAILED,
        )

        assertThatThrownBy {
            backfila.createWetRun<CatalogProductUserTranslationsToDynamoBackfill>().execute()
        }.hasStackTraceContaining("DynamoDB backfill write failed")
    }

    private fun buildProductNamed(name: String) {
        val brand = brandBuilderProvider.get().build()
        productBuilderProvider.get()
            .setName(name)
            .build(brand)
        // Clear anything captured during product creation so assertions only see backfill writes.
        translatorClient.clear()
    }

    private fun writtenItems(): List<WriteTranslationForLocaleRequestItem> =
        translatorClient.writeTranslationForLocaleProtoRequests.flatMap { it.requestItems }
}
