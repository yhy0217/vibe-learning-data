package com.faire.catalogs.product_attribute_coverage.endpoint

import com.faire.api.isSessionException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageTestUtil
import com.faire.catalogs.proto.GetProductAttributeCoveragePhaseRequest
import com.faire.catalogs.proto.GetProductAttributeCoveragePhaseResponse
import com.faire.catalogs.proto.GetProductAttributeCoverageSummaryRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireIcon
import com.faire.proto.product.ProductAttributeCoveragePhase
import com.faire.proto.product.ProductAttributeCoverageSummaryResponse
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
internal class ProductAttributeCoverageActionsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var testUtil: ProductAttributeCoverageTestUtil

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var retailersPosInternalClient: FakeRetailersPosInternalClient

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
        testUtil.replicateFairePlusDetails(brand)
    }

    @Test
    fun `summary maps the Faire bulk editor flow to the response`() {
        testUtil.createOptionsWithMissingGtin(brand, count = 10)

        val response = brandUserTester.getProductAttributeCoverageSummary(brand)
        with(response) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(bannerBodyText).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.banner_body_text.gtin", 10L),
            )
            assertThat(bannerCta).isEqualTo(stringTranslator.get("brand_products_page_attribute_coverage.banner_cta"))
            assertThat(bannerCtaLink).contains("/brand-portal/my-shop/products/bulk-edit")
            assertThat(bannerIcon!!.type).isEqualTo(FaireIcon.Type.CAUTION)
            assertThat(shopifyModalTitle).isNull()
            assertThat(shopifyModalBodyText).isNull()
            assertThat(shopifyModalCta).isNull()
            assertThat(shopifyModalCtaLink).isNull()
            assertThat(shopifyModalCancel).isNull()
        }
    }

    @Test
    fun `summary maps the Shopify flow to the response`() {
        testUtil.createOptionsWithMissingGtin(brand, count = 10)
        retailersPosInternalClient.enableContentSync(brand.token)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(brand.token, 10)

        val response = brandUserTester.getProductAttributeCoverageSummary(brand)
        with(response) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(shopifyModalTitle).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_title.gtin"),
            )
            assertThat(shopifyModalCta).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_cta"),
            )
            assertThat(shopifyModalCtaLink).isNotNull()
            assertThat(shopifyModalCancel).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_cancel"),
            )
            assertThat(bannerCtaLink).isNull()
        }
    }

    @Test
    fun `summary rejects a brand that is not the session brand`() {
        val otherBrand = brandBuilderProvider.get().build()

        assertThatThrownBy { brandUserTester.getProductAttributeCoverageSummary(otherBrand) }.isSessionException()
    }

    @Test
    fun `phase returns the brand phase`() {
        testUtil.createOptionsWithGtinButMissingKeyAttributes(brand, count = 10)

        assertThat(brandUserTester.getProductAttributeCoveragePhase(brand).phase)
            .isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
    }

    @Test
    fun `phase rejects a brand that is not the session brand`() {
        val otherBrand = brandBuilderProvider.get().build()

        assertThatThrownBy { brandUserTester.getProductAttributeCoveragePhase(otherBrand) }.isSessionException()
    }

    private fun BrandUserTester.getProductAttributeCoverageSummary(brand: BrandEvent): ProductAttributeCoverageSummaryResponse =
        action<GetProductAttributeCoverageSummaryAction>()
            .GetProductAttributeCoverageSummary(GetProductAttributeCoverageSummaryRequest(brandToken = brand.token.id))

    private fun BrandUserTester.getProductAttributeCoveragePhase(brand: BrandEvent): GetProductAttributeCoveragePhaseResponse =
        action<GetProductAttributeCoveragePhaseAction>()
            .GetProductAttributeCoveragePhase(GetProductAttributeCoveragePhaseRequest(brandToken = brand.token.id))
}
