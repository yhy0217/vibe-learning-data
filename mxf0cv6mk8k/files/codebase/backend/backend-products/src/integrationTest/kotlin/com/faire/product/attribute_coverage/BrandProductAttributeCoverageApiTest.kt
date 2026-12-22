package com.faire.product.attribute_coverage

import com.faire.api.isForbidden
import com.faire.brands.backend_views.BrandAccountQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.attribute_coverage.test_rule.AttributeCoverageIntegrationTestModule
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.UserRole
import com.faire.proto.product.ProductAttributeCoveragePhase
import com.faire.shop_integration.client.FakeRetailersPosInternalClient
import com.faire.test.BrandBuilder
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_PLUS)
@MiskTest(startService = true)
internal class BrandProductAttributeCoverageApiTest {
    @MiskTestModule
    private val module = AttributeCoverageIntegrationTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testUtil: ProductAttributeCoverageTestUtil

    @Inject
    private lateinit var retailersPosInternalClient: FakeRetailersPosInternalClient

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var fairePlusBrand: Brand
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var fairePlusBrandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        fairePlusBrand = brandBuilderProvider.get().create()
        fairePlusBrandToken = fairePlusBrand.token!!.toToken()
        brandUserTester = brandUserTesterFactory.create(fairePlusBrandToken)
        retailerUserTester = retailerUserTesterFactory.signUp()
        transactor.callPrimary { session ->
            val brandAccount = BrandAccountQueries.singleByBrandToken(session, fairePlusBrandToken)
            brandAccount.isFairePlusBrand = true
            session.save(brandAccount)

            testUtil.setValidDefaultBrandFairePlusDetails(session, fairePlusBrandToken)
        }
    }

    @Test
    fun `returns forbidden when user is not authorized to view brand data`() {
        // Retailer users don't have a brand token in their session, so they shouldn't be able to access this endpoint
        assertThatThrownBy {
            retailerUserTester.getProductAttributeCoverageSummary()
        }.isForbidden()
    }

    @Test
    fun `allows access when brand user has MAKER role and MANAGE_CATALOG_PRODUCTS capability`() {
        // The default brandUserTester has MAKER role and all capabilities by default
        val response = brandUserTester.getProductAttributeCoverageSummary()
        assertThat(response.phase).isNotNull()
    }

    @Test
    fun `allows access when brand user has MAKER_EDITOR role`() {
        val brandUserWithMakerEditorRole = brandUserTesterFactory.create(
            brand = fairePlusBrand,
            roles = listOf(UserRole.MAKER_EDITOR),
        )
        val response = brandUserWithMakerEditorRole.getProductAttributeCoverageSummary()
        assertThat(response.phase).isNotNull()
    }

    @Test
    fun `response correctly maps summary fields to response proto`() {
        testUtil.createProductsWithMissingGtin(count = 10, brand = fairePlusBrand)
        val response = brandUserTester.getProductAttributeCoverageSummary()
        with(response) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(bannerBodyText).isNotNull()
            assertThat(bannerBodyText).contains("10")
            assertThat(bannerCta).isNotNull()
            assertThat(bannerCta).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.banner_cta"),
            )
            // bannerCtaLink maps from summary.faireBulkProductEditLink
            assertThat(bannerCtaLink).isNotNull()
            assertThat(bannerCtaLink).contains("/brand-portal/my-shop/products/bulk-edit")
            assertThat(bannerCtaLink).contains("GTIN=true")
            assertThat(bannerCtaLink).contains("columns=gtin")
            assertThat(bannerIcon).isNotNull()
            assertThat(bannerIcon!!.type).isEqualTo(FaireIcon.Type.CAUTION)
            assertThat(shopifyModalTitle).isNull()
            assertThat(shopifyModalBodyText).isNull()
            assertThat(shopifyModalCta).isNull()
            assertThat(shopifyModalCtaLink).isNull()
            assertThat(shopifyModalCancel).isNull()
        }
    }

    @Test
    fun `response correctly maps Shopify summary fields when content sync is enabled`() {
        testUtil.createProductsWithMissingGtin(count = 10, brand = fairePlusBrand)
        retailersPosInternalClient.enableContentSync(fairePlusBrandToken)
        retailersPosInternalClient.setupMockNumActiveShopifyMatchedProductOptionsMissingAttributes(fairePlusBrandToken, 10)

        val response = brandUserTester.getProductAttributeCoverageSummary()
        with(response) {
            assertThat(phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
            assertThat(numOfActiveProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(numOfActiveShopifyProductOptionsMissingKeyAttribute).isEqualTo(10L)
            assertThat(shopifyModalTitle).isNotNull()
            assertThat(shopifyModalTitle).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_title.gtin"),
            )
            assertThat(shopifyModalBodyText).isNotNull()
            assertThat(shopifyModalBodyText).contains("10")
            assertThat(shopifyModalCta).isNotNull()
            assertThat(shopifyModalCta).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_cta"),
            )
            // shopifyModalCtaLink maps from summary.shopifyBulkProductEditLink
            assertThat(shopifyModalCtaLink).isNotNull()
            assertThat(shopifyModalCancel).isNotNull()
            assertThat(shopifyModalCancel).isEqualTo(
                stringTranslator.get("brand_products_page_attribute_coverage.shopify_modal_cancel"),
            )
            // When Shopify link is present, Faire bulk editor link should not be included
            assertThat(bannerCtaLink).isNull()
        }
    }
}
