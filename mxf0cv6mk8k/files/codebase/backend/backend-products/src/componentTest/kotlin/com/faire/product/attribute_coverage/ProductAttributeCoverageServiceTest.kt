package com.faire.product.attribute_coverage

import com.faire.address.Country
import com.faire.brand.BrandComponentTestFixture
import com.faire.brand.DbBrand
import com.faire.brand.DbBrandAccount
import com.faire.brand.faire_plus.DbBrandFairePlusDetails
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig.Companion.TOO_MANY_PRODUCTS_THRESHOLD
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.DbBackendProduct
import com.faire.product.DbBackendProductOption
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.ProductComponentTestFixture
import com.faire.product.ProductOptionComponentTestFixture
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FairePlusCoiStatus
import com.faire.proto.data.FairePlusOnboardingEntryPoint
import com.faire.proto.data.FairePlusTosStatus
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.ProductAttributeCoveragePhase
import com.faire.shop_integration.client.FakeRetailersPosInternalClient
import com.faire.shop_integration.client.TestShopIntegrationClientModule
import com.faire.terms_of_service.TermsOfServiceFetcher
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.vendor.zendesk.ZendeskClient
import com.faire.vendor.zendesk.ZendeskService
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FAIRE_PLUS)
internal class ProductAttributeCoverageServiceTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(DbBrand::class, DbBrandAccount::class, DbBackendProduct::class, DbBackendProductOption::class)
        .addModules(BackendDbInfraTestModule)
        .addModules(TestShopIntegrationClientModule())
        .addModules(object : KAbstractModule() {
            override fun configure() {
                bind<ZendeskClient>().toInstance(mockk(relaxed = true))
                bind<ZendeskService>().toInstance(mockk(relaxed = true))
                bind<TermsOfServiceFetcher>().toInstance(mockk(relaxed = true))
            }
        })
        .withClassUnderTest(ProductAttributeCoverageService::class)
        .build()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var productAttributeCoverageService: ProductAttributeCoverageService

    @Inject
    private lateinit var dbBrandFairePlusDetailsFactory: DbBrandFairePlusDetails.Factory

    @Inject
    private lateinit var retailersPosInternalClient: FakeRetailersPosInternalClient

    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandAccountId: Id<DbBrandAccount>

    @Before
    fun setUp() {
        val (bt, bai) = transactor.callPrimary { session ->
            val dbBrand = BrandComponentTestFixture.create(session = session)
            val brandAccount = DbBrandAccount.create(session)
            brandAccount.brand = dbBrand
            brandAccount.isFairePlusBrand = true
            session.update(brandAccount)

            dbBrandFairePlusDetailsFactory.create(
                session = session,
                brandToken = dbBrand.token,
                onboardingEntryPoint = FairePlusOnboardingEntryPoint.MANUAL,
                onboardingStartedAt = clock.currentDateTime(),
                firstBecameFairePlusAt = clock.currentDateTime(),
                tosStatus = FairePlusTosStatus.TOS_ACCEPTED,
                tosLastAcceptedAt = clock.currentDateTime(),
                coiStatus = FairePlusCoiStatus.COI_APPROVED,
                coiLastUploadedAt = clock.currentDateTime(),
                coiLastApprovedAt = clock.currentDateTime(),
            )

            dbBrand.token to brandAccount.id
        }
        brandToken = bt
        brandAccountId = bai
    }

    @Test
    fun `getPhase returns NOT_FAIRE_PLUS_BRAND when brand is not Faire+`() {
        transactor.callPrimary { session ->
            val brandAccount = session.load(brandAccountId)
            brandAccount.isFairePlusBrand = false
            session.update(brandAccount)
        }
        val phase = productAttributeCoverageService.getPhase(brandToken)
        assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.NOT_FAIRE_PLUS_BRAND)
    }

    @Test
    fun `getPhase returns COMPLETE when brand has no products`() {
        val phase = productAttributeCoverageService.getPhase(brandToken)
        assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.COMPLETE)
    }

    @Test
    fun `getSummary returns correct phase, count, banner, and bulk editor link for MISSING_GTIN`() {
        createProductsWithMissingGtin(count = 10)
        val summary = productAttributeCoverageService.getSummary(brandToken)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)

            assertThat(bannerBodyText).isNotNull()
            assertThat(bannerBodyText).contains("10")
            assertThat(bannerCta).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.banner_cta"),
            )
            assertThat(bannerIcon).isNotNull()
            assertThat(bannerIcon!!.type).isEqualTo(FaireIcon.Type.CAUTION)

            assertThat(faireBulkProductEditLink).isNotNull()
            assertThat(faireBulkProductEditLink).contains("/brand-portal/my-shop/products/bulk-edit")
            assertThat(faireBulkProductEditLink).contains("GTIN=true")
            assertThat(faireBulkProductEditLink).contains("columns=gtin")
            assertThat(faireBulkProductEditLink).contains(brandToken.id)
        }
    }

    @Test
    fun `getSummary returns correct phase, count, banner, and bulk editor link for MISSING_KEY_ATTRIBUTES`() {
        createProductsWithGtinButMissingKeyAttributes(count = 10)
        val summary = productAttributeCoverageService.getSummary(brandToken)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)

            assertThat(bannerBodyText).isNotNull()
            assertThat(bannerBodyText).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.banner_body_text.key_attributes"),
            )
            assertThat(bannerCta).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.banner_cta"),
            )
            assertThat(bannerIcon).isNotNull()
            assertThat(bannerIcon!!.type).isEqualTo(FaireIcon.Type.CAUTION)

            assertThat(faireBulkProductEditLink).isNotNull()
            assertThat(faireBulkProductEditLink).contains("/brand-portal/my-shop/products/bulk-edit")
            assertThat(faireBulkProductEditLink).contains("useKeyAttributesFlow=true")
            assertThat(faireBulkProductEditLink).contains("columns=madeIn")
            assertThat(faireBulkProductEditLink).contains("columns=itemMeasurements")
        }
    }

    @Test
    fun `getSummary does not include extra data when phase is COMPLETE or NOT_FAIRE_PLUS_BRAND`() {
        createProductsWithAllAttributes(count = 10)
        val completeSummary = productAttributeCoverageService.getSummary(brandToken)
        assertSummaryHasNoExtraData(completeSummary, ProductAttributeCoveragePhase.COMPLETE)

        transactor.callPrimary { session ->
            val brandAccount = session.load(brandAccountId)
            brandAccount.isFairePlusBrand = false
            session.update(brandAccount)
        }
        val notFairePlusSummary = productAttributeCoverageService.getSummary(brandToken)
        assertSummaryHasNoExtraData(notFairePlusSummary, ProductAttributeCoveragePhase.NOT_FAIRE_PLUS_BRAND)
    }

    @Test
    fun `getSummary uses many products text when count exceeds threshold`() {
        createProductsWithMissingGtin(count = TOO_MANY_PRODUCTS_THRESHOLD.toInt() + 1)
        val summary = productAttributeCoverageService.getSummary(brandToken)
        assertThat(summary.bannerBodyText).isEqualTo(
            stringTranslator.get("brand_products_page_attribute_coverage.banner_body_text.gtin_many_products"),
        )
    }

    @Test
    fun `getSummary correctly calculates phase based on product mix`() {
        createProductsWithAllAttributes(count = 50)
        createProductsWithMissingGtin(count = 10)

        val summary = productAttributeCoverageService.getSummary(brandToken)
        assertThat(summary.phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
        assertThat(summary.numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
    }

    @Test
    fun `getSummary includes Shopify data when all products are Shopify matched for MISSING_GTIN`() {
        createProductsWithMissingGtin(count = 10)
        retailersPosInternalClient.enableContentSync(brandToken)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brandToken, 10)

        val summary = productAttributeCoverageService.getSummary(brandToken)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
            assertThat(isContentSyncEnabled).isTrue()
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(shopifyBulkProductEditLink).isNotNull()
            assertThat(shopifyModalTitle).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_title.gtin"),
            )
            assertThat(shopifyModalBodyText).isNotNull()
            assertThat(shopifyModalBodyText).contains("10")
            assertThat(shopifyModalCta).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_cta"),
            )
            assertThat(shopifyModalCancel).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_cancel"),
            )
            assertThat(faireBulkProductEditLink).isNull()
        }
    }

    @Test
    fun `getSummary includes Shopify data for mixed scenario with MISSING_GTIN phase`() {
        createProductsWithMissingGtin(count = 20)
        retailersPosInternalClient.enableContentSync(brandToken)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brandToken, 12)

        val summary = productAttributeCoverageService.getSummary(brandToken)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(20L)
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(12L)
            assertThat(shopifyModalBodyText).contains("20")
            assertThat(shopifyModalBodyText).contains("12")
            assertThat(faireBulkProductEditLink).isNull()
        }
    }

    @Test
    fun `getSummary falls back to Faire bulk editor when content sync enabled but no Shopify products missing`() {
        createProductsWithMissingGtin(count = 10)
        retailersPosInternalClient.enableContentSync(brandToken)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brandToken, 0)

        val summary = productAttributeCoverageService.getSummary(brandToken)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(isContentSyncEnabled).isTrue()
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(0)
            assertThat(shopifyBulkProductEditLink).isNull()
            assertThat(shopifyModalTitle).isNull()
            assertThat(shopifyModalBodyText).isNull()
            assertThat(shopifyModalCta).isNull()
            assertThat(shopifyModalCancel).isNull()
            assertThat(faireBulkProductEditLink).isNotNull()
        }
    }

    @Test
    fun `getSummary uses many products text for Shopify modal when count exceeds threshold`() {
        val numOfProducts = TOO_MANY_PRODUCTS_THRESHOLD + 1
        createProductsWithMissingGtin(count = numOfProducts.toInt())
        retailersPosInternalClient.enableContentSync(brandToken)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(
            brandToken,
            numOfProducts,
        )

        val summary = productAttributeCoverageService.getSummary(brandToken)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(shopifyModalBodyText).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_body_text.gtin_many_products"),
            )
        }
    }

    @Test
    fun `getSummary includes Shopify data when all products are Shopify matched for MISSING_KEY_ATTRIBUTES`() {
        createProductsWithGtinButMissingKeyAttributes(count = 10)
        retailersPosInternalClient.enableContentSync(brandToken)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brandToken, 10)

        val summary = productAttributeCoverageService.getSummary(brandToken)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
            assertThat(isContentSyncEnabled).isTrue()
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(shopifyBulkProductEditLink).isNotNull()
            assertThat(shopifyModalTitle).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_title.key_attributes"),
            )
            assertThat(shopifyModalBodyText).isNotNull()
            assertThat(shopifyModalCta).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_cta"),
            )
            assertThat(shopifyModalCancel).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_cancel"),
            )
            assertThat(faireBulkProductEditLink).isNull()
        }
    }

    @Test
    fun `getSummary includes Shopify data for mixed scenario with MISSING_KEY_ATTRIBUTES phase`() {
        createProductsWithGtinButMissingKeyAttributes(count = 30)
        retailersPosInternalClient.enableContentSync(brandToken)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brandToken, 20)

        val summary = productAttributeCoverageService.getSummary(brandToken)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(30L)
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(20L)
            assertThat(shopifyModalBodyText).contains("20")
            assertThat(faireBulkProductEditLink).isNull()
        }
    }

    private fun createProductsWithMissingGtin(count: Int) {
        repeat(count) {
            transactor.callPrimary { session ->
                val dbProduct = ProductComponentTestFixture.create(session = session, brandToken = brandToken)
                ProductOptionComponentTestFixture.create(
                    session = session,
                    brandToken = brandToken,
                    productToken = dbProduct.token,
                    globalTradeItemNumber = null,
                )
            }
        }
    }

    private fun createProductsWithGtinButMissingKeyAttributes(count: Int) {
        repeat(count) {
            transactor.callPrimary { session ->
                val dbProduct = ProductComponentTestFixture.create(session = session, brandToken = brandToken)
                ProductOptionComponentTestFixture.create(
                    session = session,
                    brandToken = brandToken,
                    productToken = dbProduct.token,
                    globalTradeItemNumber = GlobalTradeItemNumber("00614141453245"),
                )
            }
        }
    }

    private fun createProductsWithAllAttributes(count: Int) {
        repeat(count) {
            transactor.callPrimary { session ->
                val dbProduct = ProductComponentTestFixture.create(
                    session = session,
                    brandToken = brandToken,
                    madeInCountry = Country.USA,
                )
                ProductOptionComponentTestFixture.create(
                    session = session,
                    brandToken = brandToken,
                    productToken = dbProduct.token,
                    globalTradeItemNumber = GlobalTradeItemNumber("00614141453245"),
                    physicalMeasurements = Measurements(
                        weight = 1.0,
                        massUnit = MassUnit.POUNDS,
                        length = 1.0,
                        width = 1.0,
                        height = 1.0,
                        distanceUnit = DistanceUnit.INCHES,
                    ),
                )
            }
        }
    }

    private fun assertSummaryHasNoExtraData(
        summary: ProductAttributeCoverageSummary,
        expectedPhase: ProductAttributeCoveragePhase,
    ) {
        with(summary) {
            assertThat(phase).isEqualTo(expectedPhase)
            assertThat(bannerBodyText).isNull()
            assertThat(bannerCta).isNull()
            assertThat(bannerIcon).isNull()
            assertThat(faireBulkProductEditLink).isNull()
            assertThat(shopifyModalTitle).isNull()
            assertThat(shopifyModalBodyText).isNull()
            assertThat(shopifyModalCta).isNull()
            assertThat(shopifyBulkProductEditLink).isNull()
            assertThat(shopifyModalCancel).isNull()
            assertThat(isContentSyncEnabled).isNull()
        }
    }
}
