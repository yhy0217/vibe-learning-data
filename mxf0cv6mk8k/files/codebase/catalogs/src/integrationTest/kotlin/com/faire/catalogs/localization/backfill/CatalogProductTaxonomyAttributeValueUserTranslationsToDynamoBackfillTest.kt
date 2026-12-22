package com.faire.catalogs.localization.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_WRITES_IN_CATALOGS_260427
import com.faire.catalogs.taxonomy.createTaxonomyAttribute
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.UserRole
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
internal class CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfillTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    @Inject
    private lateinit var transactor: Transactor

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
    fun `USER free-text attribute value translation is written to Dynamo`() {
        buildProductWithStringAttributeValue("Handmade")

        backfila.createWetRun<CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill>().execute()

        val writes = writtenItems().filter { it.text == "Handmade" }
        assertThat(writes).singleElement().satisfies({ item ->
            assertThat(LocaleKey.fromProto(item.locale!!)).isEqualTo(LocaleKey.ENGLISH)
            assertThat(TranslationSource.fromProto(item.source!!)).isEqualTo(TranslationSource.USER)
        })
    }

    @Test
    fun `re-run is idempotent`() {
        buildProductWithStringAttributeValue("Handmade")

        backfila.createWetRun<CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill>().execute()
        val firstStringIds = writtenItems().mapToSet { it.localizableStringId }
        assertThat(firstStringIds).isNotEmpty()

        translatorClient.clear()

        backfila.createWetRun<CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems().mapToSet { it.localizableStringId }).isEqualTo(firstStringIds)
    }

    @Test
    fun `soft-deleted product is skipped`() {
        val productToken = buildProductWithStringAttributeValue("Handmade")
        brandUser.deleteProduct(productToken)
        translatorClient.clear()

        backfila.createWetRun<CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isEmpty()
    }

    @Test
    fun `dry run does not write to Dynamo`() {
        buildProductWithStringAttributeValue("Handmade")

        backfila.createDryRun<CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isEmpty()
    }

    @Test
    fun `stale version rejection does not fail the backfill`() {
        buildProductWithStringAttributeValue("Handmade")
        translatorClient.overrideNextWriteTranslationForLocaleStatus(
            WriteTranslationForLocaleResponseItem.Status.REJECTED_STALE_VERSION,
        )

        backfila.createWetRun<CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill>().execute()

        assertThat(writtenItems()).isNotEmpty()
    }

    @Test
    fun `failed write fails the backfill`() {
        buildProductWithStringAttributeValue("Handmade")
        translatorClient.overrideNextWriteTranslationForLocaleStatus(
            WriteTranslationForLocaleResponseItem.Status.FAILED,
        )

        assertThatThrownBy {
            backfila.createWetRun<CatalogProductTaxonomyAttributeValueUserTranslationsToDynamoBackfill>().execute()
        }.hasStackTraceContaining("DynamoDB backfill write failed")
    }

    private fun buildProductWithStringAttributeValue(stringValue: String): Token<PRODUCT> {
        val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        val attributeToken: Token<TAXONOMY_ATTRIBUTE> = adminUser.createTaxonomyAttribute(
            name = "Style",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = true,
            isFilterable = false,
            valueUpperLimit = 200,
        ).attribute!!.token!!.toToken()

        val brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        val productToken: Token<PRODUCT> = productBuilderProvider.get().build(brand).token!!.toToken()

        transactor.callPrimary { session ->
            val dbValue = productTaxonomyAttributeValueFactory.createStringProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttribute = TaxonomyAttributeQueries.findByToken(session, attributeToken),
                dbProduct = ProductQueries.findByToken(session, productToken),
                stringValue = stringValue,
                source = BRAND_TAG,
                localeKey = LocaleKey.ENGLISH,
            )
            // The free-text attribute-value factory does not populate the localizable string id (in
            // production a separate populate backfill does); set it so this backfill has work to do.
            dbValue.strValueLocalizableStringId = LocalizableStringIdentifier.generate()
            session.update(dbValue)
        }
        // Clear anything captured during product creation so assertions only see backfill writes.
        translatorClient.clear()
        return productToken
    }

    private fun writtenItems(): List<WriteTranslationForLocaleRequestItem> =
        translatorClient.writeTranslationForLocaleProtoRequests.flatMap { it.requestItems }
}
