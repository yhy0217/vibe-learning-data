package com.faire.catalogs.product_attribute_coverage.service

import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig.Companion.TOO_MANY_PRODUCTS_THRESHOLD
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageSummary
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageTestUtil
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireIcon
import com.faire.proto.product.ProductAttributeCoveragePhase
import com.faire.shop_integration.client.FakeRetailersPosInternalClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_PLUS)
internal class ProductAttributeCoverageServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var testUtil: ProductAttributeCoverageTestUtil

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var productAttributeCoverageService: ProductAttributeCoverageService

    @Inject
    private lateinit var retailersPosInternalClient: FakeRetailersPosInternalClient

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        testUtil.replicateFairePlusDetails(brand)
    }

    @Test
    fun `getPhase returns NOT_FAIRE_PLUS_BRAND when brand is not Faire+`() {
        testUtil.markBrandNotFairePlus(brand)

        assertThat(productAttributeCoverageService.getPhase(brand.token))
            .isEqualTo(ProductAttributeCoveragePhase.NOT_FAIRE_PLUS_BRAND)
    }

    @Test
    fun `getPhase throws not found when the brand has no replicated Faire+ details`() {
        val brandWithoutDetails = brandBuilderProvider.get().build()

        assertThatThrownBy { productAttributeCoverageService.getPhase(brandWithoutDetails.token) }
            .isNotFound("Brand ${brandWithoutDetails.token} does not exist or is missing core entities.")
        assertThat(TestErrorAppender.takeEntries().single().message)
            .isEqualTo("Unexpected missing Faire+ core entities for brand")
    }

    @Test
    fun `getPhase returns COMPLETE when brand has no products`() {
        assertThat(productAttributeCoverageService.getPhase(brand.token))
            .isEqualTo(ProductAttributeCoveragePhase.COMPLETE)
    }

    @Test
    fun `getSummary returns correct phase, count, banner, and bulk editor link for MISSING_GTIN`() {
        testUtil.createOptionsWithMissingGtin(brand, count = 10)

        val summary = productAttributeCoverageService.getSummary(brand.token)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
            assertThat(bannerBodyText).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.banner_body_text.gtin", 10L),
            )
            assertThat(bannerCta).isEqualTo(stringTranslator.get("brand_products_page_attribute_coverage.banner_cta"))
            assertThat(bannerIcon!!.type).isEqualTo(FaireIcon.Type.CAUTION)
            assertThat(faireBulkProductEditLink).contains("/brand-portal/my-shop/products/bulk-edit")
            assertThat(faireBulkProductEditLink).contains("GTIN=true")
            assertThat(faireBulkProductEditLink).contains("columns=gtin")
            assertThat(faireBulkProductEditLink).contains(brand.token.id)
        }
    }

    @Test
    fun `getSummary returns correct phase, count, banner, and bulk editor link for MISSING_KEY_ATTRIBUTES`() {
        testUtil.createOptionsWithGtinButMissingKeyAttributes(brand, count = 10)

        val summary = productAttributeCoverageService.getSummary(brand.token)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
            assertThat(bannerBodyText).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.banner_body_text.key_attributes"),
            )
            assertThat(bannerCta).isEqualTo(stringTranslator.get("brand_products_page_attribute_coverage.banner_cta"))
            assertThat(bannerIcon!!.type).isEqualTo(FaireIcon.Type.CAUTION)
            assertThat(faireBulkProductEditLink).contains("/brand-portal/my-shop/products/bulk-edit")
            assertThat(faireBulkProductEditLink).contains("useKeyAttributesFlow=true")
            assertThat(faireBulkProductEditLink).contains("columns=madeIn")
            assertThat(faireBulkProductEditLink).contains("columns=itemMeasurements")
        }
    }

    @Test
    fun `getSummary does not include extra data when phase is COMPLETE`() {
        testUtil.createOptionsWithAllAttributes(brand, count = 10)

        assertSummaryHasNoExtraData(
            productAttributeCoverageService.getSummary(brand.token),
            ProductAttributeCoveragePhase.COMPLETE,
        )
    }

    @Test
    fun `getSummary does not include extra data when phase is NOT_FAIRE_PLUS_BRAND`() {
        testUtil.createOptionsWithMissingGtin(brand, count = 10)
        testUtil.markBrandNotFairePlus(brand)

        assertSummaryHasNoExtraData(
            productAttributeCoverageService.getSummary(brand.token),
            ProductAttributeCoveragePhase.NOT_FAIRE_PLUS_BRAND,
        )
    }

    @Test
    fun `getSummary uses many products text when count exceeds threshold`() {
        testUtil.createOptionsWithMissingGtin(brand, count = TOO_MANY_PRODUCTS_THRESHOLD.toInt() + 1)

        assertThat(productAttributeCoverageService.getSummary(brand.token).bannerBodyText).isEqualTo(
            stringTranslator.get("brand_products_page_attribute_coverage.banner_body_text.gtin_many_products"),
        )
    }

    @Test
    fun `getSummary correctly calculates phase based on product mix`() {
        testUtil.createOptionsWithAllAttributes(brand, count = 50)
        testUtil.createOptionsWithMissingGtin(brand, count = 10)

        val summary = productAttributeCoverageService.getSummary(brand.token)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
        }
    }

    @Test
    fun `getSummary includes Shopify data when all products are Shopify matched for MISSING_GTIN`() {
        testUtil.createOptionsWithMissingGtin(brand, count = 10)
        retailersPosInternalClient.enableContentSync(brand.token)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brand.token, 10)

        val summary = productAttributeCoverageService.getSummary(brand.token)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
            assertThat(isContentSyncEnabled).isTrue()
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(shopifyBulkProductEditLink).isNotNull()
            assertThat(shopifyModalTitle).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_title.gtin"),
            )
            assertThat(shopifyModalBodyText).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_body_text.gtin_all", 10L),
            )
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
        testUtil.createOptionsWithMissingGtin(brand, count = 20)
        retailersPosInternalClient.enableContentSync(brand.token)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brand.token, 12)

        val summary = productAttributeCoverageService.getSummary(brand.token)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(20L)
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(12L)
            assertThat(shopifyModalBodyText).isEqualTo(
                stringTranslator.get(
                    "brand_products_page_attribute_coverage.shopify_modal_body_text.gtin_mixed",
                    20L,
                    12L,
                ),
            )
            assertThat(faireBulkProductEditLink).isNull()
        }
    }

    @Test
    fun `getSummary falls back to Faire bulk editor when content sync enabled but no Shopify products missing`() {
        testUtil.createOptionsWithMissingGtin(brand, count = 10)
        retailersPosInternalClient.enableContentSync(brand.token)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brand.token, 0)

        val summary = productAttributeCoverageService.getSummary(brand.token)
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
        testUtil.createOptionsWithMissingGtin(brand, count = numOfProducts.toInt())
        retailersPosInternalClient.enableContentSync(brand.token)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(
            brand.token,
            numOfProducts,
        )

        val summary = productAttributeCoverageService.getSummary(brand.token)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(shopifyModalBodyText).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_body_text.gtin_many_products"),
            )
        }
    }

    @Test
    fun `getSummary includes Shopify data when all products are Shopify matched for MISSING_KEY_ATTRIBUTES`() {
        testUtil.createOptionsWithGtinButMissingKeyAttributes(brand, count = 10)
        retailersPosInternalClient.enableContentSync(brand.token)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brand.token, 10)

        val summary = productAttributeCoverageService.getSummary(brand.token)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(10L)
            assertThat(isContentSyncEnabled).isTrue()
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(shopifyBulkProductEditLink).isNotNull()
            assertThat(shopifyModalTitle).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_title.key_attributes"),
            )
            assertThat(shopifyModalBodyText).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_body_text.key_attributes_all"),
            )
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
        testUtil.createOptionsWithGtinButMissingKeyAttributes(brand, count = 30)
        retailersPosInternalClient.enableContentSync(brand.token)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brand.token, 20)

        val summary = productAttributeCoverageService.getSummary(brand.token)
        with(summary) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
            assertThat(numOfActiveProductOptionsMissingKeyAttributes).isEqualTo(30L)
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(20L)
            assertThat(shopifyModalBodyText).isEqualTo(
                stringTranslator.get(
                    "brand_products_page_attribute_coverage.shopify_modal_body_text.key_attributes_mixed",
                    20L,
                ),
            )
            assertThat(faireBulkProductEditLink).isNull()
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
