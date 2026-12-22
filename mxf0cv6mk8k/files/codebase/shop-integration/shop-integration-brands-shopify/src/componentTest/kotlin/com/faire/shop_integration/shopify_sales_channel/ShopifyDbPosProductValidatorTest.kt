package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator.Companion.MAX_SUPPORTED_PRODUCT_VARIANTS
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariationOrdering
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

private val BRAND_CURRENCY = CurrencyUnit.EUR

/**
 * Covers [ShopifyDbPosProductValidator]'s required-field decision matrix directly against manually seeded
 * `DbPosProduct` / `DbPosProductOption` rows, instead of a full Shopify-to-Faire catalog import. Whether an invalid
 * product is actually excluded from a catalog import, and whether a description-missing product still imports, stay
 * covered by `BrandCatalogImportValidationTest`.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyDbPosProductValidatorTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var validator: ShopifyDbPosProductValidator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never runs, so the
        // schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        brandToken = Token.generate()
        testSetupHelper.createBrand(brandToken = brandToken, shopCurrency = BRAND_CURRENCY)

        transactor.callPrimary { session ->
            val dbPosLink = posLinkFactory.create(session, posType = RetailerPosType.SHOPIFY, linkingData = null)
            brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )

            posLinkId = dbPosLink.id
            posLinkToken = dbPosLink.token
        }
    }

    @Test
    fun `fully valid product is not marked invalid`() {
        val posProductId = seedProduct()

        val results = validate(posProductId)

        assertThat(results.productImageMissing).isFalse()
        assertThat(results.productOptionPricesMissing).isFalse()
        assertThat(results.productOptionsHaveNonPositivePrices).isFalse()
        assertThat(results.productOptionPricesMismatchBrandCurrency).isFalse()
        assertThat(results.productHasMoreThanThreeVariants).isFalse()
        assertThat(results.productHasMoreThanMaxSupportedOptions).isFalse()
        assertThat(isValidForImport(posProductId)).isTrue()
    }

    @Test
    fun `product missing an image is marked invalid`() {
        val posProductId = seedProduct(hasImage = false)

        val results = validate(posProductId)

        assertThat(results.productImageMissing).isTrue()
        assertThat(isValidForImport(posProductId)).isFalse()
    }

    @Test
    fun `product with no option prices is marked invalid`() {
        val posProductId = seedProduct(optionPrices = listOf())

        val results = validate(posProductId)

        assertThat(results.productOptionPricesMissing).isTrue()
        assertThat(isValidForImport(posProductId)).isFalse()
    }

    @Test
    fun `product with a non-positive option price is marked invalid`() {
        val posProductId = seedProduct(optionPrices = listOf(BRAND_CURRENCY.toString() to 0L))

        val results = validate(posProductId)

        assertThat(results.productOptionsHaveNonPositivePrices).isTrue()
        assertThat(results.productOptionPricesMismatchBrandCurrency).isFalse()
        assertThat(isValidForImport(posProductId)).isFalse()
    }

    @Test
    fun `product priced in a currency other than USD or the brand currency is marked invalid`() {
        val posProductId = seedProduct(optionPrices = listOf(CurrencyUnit.GBP.toString() to 1_000L))

        val results = validate(posProductId)

        assertThat(results.productOptionPricesMismatchBrandCurrency).isTrue()
        assertThat(isValidForImport(posProductId)).isFalse()
    }

    @Test
    fun `product priced in USD is valid even when the brand currency is not USD`() {
        val posProductId = seedProduct(optionPrices = listOf(CurrencyUnit.USD.toString() to 1_000L))

        val results = validate(posProductId)

        assertThat(results.productOptionPricesMismatchBrandCurrency).isFalse()
        assertThat(isValidForImport(posProductId)).isTrue()
    }

    @Test
    fun `product with more than three variants is marked invalid`() {
        val posProductId = seedProduct(variantAxesCount = MAX_SUPPORTED_PRODUCT_VARIANTS + 1)

        val results = validate(posProductId)

        assertThat(results.productHasMoreThanThreeVariants).isTrue()
        assertThat(isValidForImport(posProductId)).isFalse()
    }

    @Test
    fun `product with more options than the max supported setting is marked invalid`() {
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS, 2)
        val posProductId = seedProduct(totalOptions = 3)

        val results = validate(posProductId)

        assertThat(results.productHasMoreThanMaxSupportedOptions).isTrue()
        assertThat(isValidForImport(posProductId)).isFalse()
    }

    @Test
    fun `a deleted option with no price does not count towards price validation`() {
        val posProductId = seedProduct()
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbPosLink = session.load(posLinkId)
            val deletedOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = "deleted-option-${UUID.randomUUID()}",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            )
            deletedOption.delete()
            session.save(deletedOption)
        }

        val results = validate(posProductId)

        assertThat(results.productOptionPricesMissing).isFalse()
        assertThat(isValidForImport(posProductId)).isTrue()
    }

    @Test
    fun `no feedback job is triggered for a fully valid product`() {
        val posProductId = seedProduct()

        validate(posProductId)

        assertThat(jobPublisher.takePublishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()).isEmpty()
    }

    @Test
    fun `a feedback job is triggered when a product fails validation`() {
        val posProductId = seedProduct(hasImage = false)

        validate(posProductId)

        assertThat(jobPublisher.takePublishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()).hasSize(1)
    }

    @Test
    fun `a feedback job is triggered when a previously invalid product becomes valid`() {
        val posProductId = seedProduct(hasImage = false)
        validate(posProductId)
        jobPublisher.takePublishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbPosImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = null,
                externalUrl = "https://example.com/${dbPosProduct.id}-added.png",
                externalId = "image-${dbPosProduct.id}-added",
                status = DbPosImageV2.Status.READY,
            )
            dbPosProduct.imagesV2 = mutableListOf(dbPosImage)
            session.update(dbPosProduct)
        }

        validate(posProductId)

        assertThat(isValidForImport(posProductId)).isTrue()
        assertThat(jobPublisher.takePublishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()).hasSize(1)
    }

    @Test
    fun `re-validating after the brand currency changes to match a previously mismatched price clears the error`() {
        val posProductId = seedProduct(optionPrices = listOf(CurrencyUnit.CAD.toString() to 1_000L))
        validate(posProductId)
        assertThat(isValidForImport(posProductId)).isFalse()

        transactor.callPrimary { session ->
            val dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken)
            dbFaireBrand.shopCurrency = CurrencyUnit.CAD
            session.update(dbFaireBrand)
        }
        validate(posProductId)

        assertThat(isValidForImport(posProductId)).isTrue()
    }

    private fun validate(posProductId: Id<DbPosProduct>): ValidationFlags {
        validator.validateAndPostProductResourceFeedback(posLinkToken, posProductId)

        return transactor.callPrimaryReadOnly { session ->
            val results = ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)!!
            ValidationFlags(
                productImageMissing = results.productImageMissing,
                productOptionPricesMissing = results.productOptionPricesMissing,
                productOptionsHaveNonPositivePrices = results.productOptionsHaveNonPositivePrices,
                productOptionPricesMismatchBrandCurrency = results.productOptionPricesMismatchBrandCurrency,
                productHasMoreThanThreeVariants = results.productHasMoreThanThreeVariants,
                productHasMoreThanMaxSupportedOptions = results.productHasMoreThanMaxSupportedOptions,
            )
        }
    }

    private fun isValidForImport(posProductId: Id<DbPosProduct>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            ShopifyPosProductValidationResultsQueries.findValidByPosProductIds(session, setOf(posProductId))
        }.contains(posProductId)
    }

    private fun seedProduct(
        hasImage: Boolean = true,
        variantAxesCount: Int = 1,
        totalOptions: Int? = null,
        optionPrices: List<Pair<String, Long>> = listOf(BRAND_CURRENCY.toString() to 1_000L),
    ): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbPosProduct = DbPosProduct(dbPosLink, "product-${UUID.randomUUID()}")
            dbPosProduct.external_updated_at = clock.currentInstant()
            dbPosProduct.transientJson = "{}"
            dbPosProduct.totalOptions = totalOptions
            session.save(dbPosProduct)

            if (hasImage) {
                val dbPosImage = DbPosImageV2.Factory.create(
                    session = session,
                    sourceUrl = null,
                    externalUrl = "https://example.com/${dbPosProduct.id}.png",
                    externalId = "image-${dbPosProduct.id}",
                    status = DbPosImageV2.Status.READY,
                )
                dbPosProduct.imagesV2 = mutableListOf(dbPosImage)
                session.update(dbPosProduct)
            }

            repeat(variantAxesCount) { index ->
                session.save(
                    DbPosVariationOrdering(
                        name = "Variant$index",
                        values = listOf("A", "B"),
                        posProduct = dbPosProduct,
                        index = index,
                    ),
                )
            }

            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = "option-${dbPosProduct.id}",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            )
            session.save(dbPosProductOption)

            for ((currencyCode, priceMinor) in optionPrices) {
                session.save(
                    DbPosProductOptionPrice(
                        posLinkId = dbPosLink.id,
                        dbPosProductOption = dbPosProductOption,
                        currencyCode = currencyCode,
                        priceMinor = priceMinor,
                    ),
                )
            }

            dbPosProduct.id
        }
    }
}

private data class ValidationFlags(
    val productImageMissing: Boolean,
    val productOptionPricesMissing: Boolean,
    val productOptionsHaveNonPositivePrices: Boolean,
    val productOptionPricesMismatchBrandCurrency: Boolean,
    val productHasMoreThanThreeVariants: Boolean,
    val productHasMoreThanMaxSupportedOptions: Boolean,
)
