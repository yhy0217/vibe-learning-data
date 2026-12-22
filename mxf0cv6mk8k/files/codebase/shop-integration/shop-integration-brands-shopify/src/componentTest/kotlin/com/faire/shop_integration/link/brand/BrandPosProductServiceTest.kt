package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_BRAND_PORTAL
import com.faire.shop_integration.ShopifySalesChannelBannerType.MISSING_REQUIRED_INFO_SALES_CHANNEL
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelBannerService
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinker
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.concurrent.TimeUnit

/**
 * Covers [BrandPosProductService.getProductsMissingRequiredInfoByBannerType] directly against seeded
 * validation-result rows. Whether a Shopify product pull correctly computes those validation flags is
 * covered separately by ShopifyPosProductValidationTest; this suite only verifies the retrieval and
 * banner-dismissal filtering logic.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandPosProductServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var shopifyBrandOAuthService: ShopifyBrandOAuthService

    @Inject
    private lateinit var linkScoping: BrandLinkScoping

    @Inject
    private lateinit var brandPosProductService: BrandPosProductService

    @Inject
    private lateinit var bannerService: ShopifySalesChannelBannerService

    @Inject
    private lateinit var validationResultsFactory: DbShopifyPosProductValidationResults.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private val brandToken: Token<BRAND> = Token.generate()
    private lateinit var dbPosLink: DbPosLink

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        testSetupHelper.createBrand(brandToken = brandToken, shopCurrency = CurrencyUnit.EUR)

        dbPosLink = transactor.callPrimary { session ->
            val newDbPosLink = posLinker.createLink(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = "merchant-${brandToken.id}",
                    accessToken = "access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
            posLinker.advanceStateFromLinkingToLinked(session, newDbPosLink)

            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = newDbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            dbBrandLink.moveToLinkedState()
            session.save(dbBrandLink)

            newDbPosLink
        }
    }

    @Test
    fun `excludes a product whose validation results have no required-info errors`() {
        seedProduct(externalId = "no-errors")

        assertThat(getMissingRequiredInfoProductIds()).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(RequiredInfoFlag::class)
    fun `includes a product once its validation results flag a required-info error`(flag: RequiredInfoFlag) {
        val externalId = "flagged-product"
        seedProduct(
            externalId = externalId,
            productImageMissing = flag == RequiredInfoFlag.IMAGE_MISSING,
            productOptionPricesMissing = flag == RequiredInfoFlag.OPTION_PRICES_MISSING,
            productOptionsHaveNonPositivePrices = flag == RequiredInfoFlag.NON_POSITIVE_OPTION_PRICES,
            productOptionPricesMismatchBrandCurrency = flag == RequiredInfoFlag.OPTION_PRICES_MISMATCH_BRAND_CURRENCY,
        )

        assertThat(getMissingRequiredInfoProductIds()).containsExactly(externalId)
    }

    @Test
    fun `stops returning a product once its validation results no longer flag any required-info error`() {
        val externalId = "fixed-product"
        seedProduct(externalId = externalId, productImageMissing = true)
        assertThat(getMissingRequiredInfoProductIds()).containsExactly(externalId)

        clock.advance(2, TimeUnit.HOURS)
        updateValidationResults(externalId, productImageMissing = false)

        assertThat(getMissingRequiredInfoProductIds()).isEmpty()
    }

    @Test
    fun `excludes a product once its banner has been dismissed`() {
        val externalId = "dismissed-product"
        seedProduct(externalId = externalId, productImageMissing = true)
        assertThat(getMissingRequiredInfoProductIds()).containsExactly(externalId)

        clock.advance(1, TimeUnit.SECONDS)
        dismissBanner(MISSING_REQUIRED_INFO_BRAND_PORTAL)

        assertThat(getMissingRequiredInfoProductIds()).isEmpty()
    }

    @Test
    fun `includes a product added after the banner was dismissed`() {
        dismissBanner(MISSING_REQUIRED_INFO_BRAND_PORTAL)
        clock.advance(2, TimeUnit.HOURS)

        val externalId = "added-after-dismissal"
        seedProduct(externalId = externalId, productImageMissing = true)

        assertThat(getMissingRequiredInfoProductIds()).containsExactly(externalId)
    }

    @Test
    fun `includes a product updated after the banner was dismissed even if it was already flagged before`() {
        val staysDismissed = "stays-dismissed"
        val updatedAfterDismissal = "updated-after-dismissal"
        seedProduct(externalId = staysDismissed, productOptionPricesMissing = true)
        seedProduct(externalId = updatedAfterDismissal, productImageMissing = true, productOptionPricesMissing = true)

        clock.advance(1, TimeUnit.SECONDS)
        dismissBanner(MISSING_REQUIRED_INFO_BRAND_PORTAL)
        assertThat(getMissingRequiredInfoProductIds()).isEmpty()

        clock.advance(1, TimeUnit.DAYS)
        updateValidationResults(updatedAfterDismissal, productOptionsHaveNonPositivePrices = true)

        assertThat(getMissingRequiredInfoProductIds()).containsExactly(updatedAfterDismissal)
    }

    @Test
    fun `tracks banner dismissals independently per banner type`() {
        val externalId = "shared-across-banners"
        seedProduct(externalId = externalId, productImageMissing = true)

        assertThat(getMissingRequiredInfoProductIds(MISSING_REQUIRED_INFO_BRAND_PORTAL)).containsExactly(externalId)
        assertThat(getMissingRequiredInfoProductIds(MISSING_REQUIRED_INFO_SALES_CHANNEL)).containsExactly(externalId)

        clock.advance(1, TimeUnit.SECONDS)
        dismissBanner(MISSING_REQUIRED_INFO_BRAND_PORTAL)

        assertThat(getMissingRequiredInfoProductIds(MISSING_REQUIRED_INFO_BRAND_PORTAL)).isEmpty()
        assertThat(getMissingRequiredInfoProductIds(MISSING_REQUIRED_INFO_SALES_CHANNEL)).containsExactly(externalId)
    }

    private fun getMissingRequiredInfoProductIds(
        bannerType: ShopifySalesChannelBannerType = MISSING_REQUIRED_INFO_BRAND_PORTAL,
    ): List<String> {
        return linkScoping.inFaireBrandScope(brandToken, false) {
            brandPosProductService.getProductsMissingRequiredInfoByBannerType(bannerType)
        }
    }

    private fun dismissBanner(bannerType: ShopifySalesChannelBannerType) {
        linkScoping.inFaireBrandScope(brandToken, false) {
            bannerService.dismissBanner(dismissedAt = clock.currentInstant().toEpochMilli(), bannerType = bannerType)
        }
    }

    private fun seedProduct(
        externalId: String,
        productImageMissing: Boolean = false,
        productOptionPricesMissing: Boolean = false,
        productOptionsHaveNonPositivePrices: Boolean = false,
        productOptionPricesMismatchBrandCurrency: Boolean = false,
    ) {
        transactor.callPrimary { session ->
            val dbPosProduct = DbPosProduct(dbPosLink, externalId).apply {
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            }
            session.save(dbPosProduct)

            validationResultsFactory.create(
                session = session,
                dbPosProduct = dbPosProduct,
                productImageMissing = productImageMissing,
                productOptionPricesMissing = productOptionPricesMissing,
                productOptionsHaveNonPositivePrices = productOptionsHaveNonPositivePrices,
                productOptionPricesMismatchBrandCurrency = productOptionPricesMismatchBrandCurrency,
                productHasMoreThanThreeOptions = false,
                productHasMoreThanMaxSupportedVariants = false,
            )
        }
    }

    private fun updateValidationResults(
        externalId: String,
        productImageMissing: Boolean? = null,
        productOptionsHaveNonPositivePrices: Boolean? = null,
    ) {
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(session, dbPosLink.id, externalId)
            val dbValidationResults =
                ShopifyPosProductValidationResultsQueries.findByPosProductId(session, dbPosProduct.id)!!
            if (productImageMissing != null) {
                dbValidationResults.productImageMissing = productImageMissing
            }
            if (productOptionsHaveNonPositivePrices != null) {
                dbValidationResults.productOptionsHaveNonPositivePrices = productOptionsHaveNonPositivePrices
            }
            session.update(dbValidationResults)
        }
    }

    enum class RequiredInfoFlag {
        IMAGE_MISSING,
        OPTION_PRICES_MISSING,
        NON_POSITIVE_OPTION_PRICES,
        OPTION_PRICES_MISMATCH_BRAND_CURRENCY,
    }
}
