package com.faire.product.attribute_coverage

import com.faire.brand.homepage_banners.dismissBanner
import com.faire.brand.homepage_banners.getBannerOfName
import com.faire.brands.backend_views.BrandAccountQueries
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.attribute_coverage.test_rule.AttributeCoverageIntegrationTestModule
import com.faire.proto.brand.homepage_banners.BrandHomepageBannerName.TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.test.BrandBuilder
import com.faire.users.BrandUserTester
import com.faire.users.setLocale
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_PLUS)
@MiskTest(startService = true)
internal class TooManyProductOptionsMissingKeyAttributesBannerTest {
    @MiskTestModule
    private val module = AttributeCoverageIntegrationTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var testUtil: ProductAttributeCoverageTestUtil

    private lateinit var fairePlusBrand: Brand
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var fairePlusBrandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        fairePlusBrand = brandBuilderProvider.get().create()
        fairePlusBrandToken = fairePlusBrand.token!!.toToken()
        brandUserTester = brandUserTesterFactory.create(fairePlusBrandToken)
        transactor.callPrimary { session ->
            val brandAccount = BrandAccountQueries.singleByBrandToken(session, fairePlusBrandToken)
            brandAccount.isFairePlusBrand = true
            session.save(brandAccount)

            testUtil.setValidDefaultBrandFairePlusDetails(session, fairePlusBrandToken)
        }
    }

    @Test
    fun `should return banner with correct data when brand has products missing key attributes`() {
        // Create products with GTIN but missing weight/dimensions/country
        testUtil.createProductsWithGtinButMissingKeyAttributes(count = 10, brand = fairePlusBrand)

        val banner = brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)
        assertThat(banner).isNotNull()

        with(banner!!) {
            assertThat(title).isEqualTo(
                stringTranslator.get("brand_homepage_banners.many_product_options_missing_key_attributes.title"),
            )
            assertThat(bodyText).isEqualTo(
                stringTranslator.get("brand_homepage_banners.many_product_options_missing_key_attributes.body_text"),
            )
            assertThat(cta).isEqualTo(
                stringTranslator.get("brand_homepage_banners.many_product_options_missing_key_attributes.cta"),
            )
            assertThat(ctaUrl).contains("/brand-portal/my-shop/products")
            assertThat(isCtaTargetNewTab).isFalse()
            assertThat(icon!!.type).isEqualTo(FaireIcon.Type.ANNOUNCEMENT)
            assertThat(isDismissible).isTrue()
        }
    }

    @Test
    fun `should not return banner when brand is not Faire+`() {
        testUtil.createProductsWithGtinButMissingKeyAttributes(count = 10, brand = fairePlusBrand)

        transactor.callPrimary { session ->
            val brandAccount = BrandAccountQueries.singleByBrandToken(session, fairePlusBrandToken)
            brandAccount.isFairePlusBrand = false
            session.save(brandAccount)
        }

        assertThat(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)).isNull()
    }

    @Test
    fun `should not return banner when it has been dismissed`() {
        testUtil.createProductsWithGtinButMissingKeyAttributes(count = 10, brand = fairePlusBrand)

        // Verify that the banner shows initially since it is not yet dismissed
        assertThat(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)).isNotNull()

        brandUserTester.dismissBanner(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)

        // Verify that the banner no longer shows since it was dismissed
        assertThat(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)).isNull()
    }

    @Test
    fun `should not return banner when brand has no products`() {
        assertThat(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)).isNull()
    }

    @Test
    fun `should not return banner when less than coverage threshold of products are missing key attributes`() {
        // Create enough products with all attributes so that we are under the threshold
        // -1 to put us under the threshold
        val numOfProductsWithMissingKeyAttributes = (ProductAttributeCoveragePhaseResolver.COVERAGE_THRESHOLD * 100) - 1
        val numOfProductsWithAllAttributes = 100 - numOfProductsWithMissingKeyAttributes
        testUtil.createProductsWithAllAttributes(count = numOfProductsWithAllAttributes.toInt(), brand = fairePlusBrand)
        testUtil.createProductsWithGtinButMissingKeyAttributes(count = numOfProductsWithMissingKeyAttributes.toInt(), brand = fairePlusBrand)

        assertThat(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)).isNull()
    }

    @Test
    fun `should return banner when exactly coverage threshold of products are missing key attributes`() {
        // Create enough products with all attributes so that we are exactly on the threshold
        val numOfProductsWithMissingKeyAttributes = (ProductAttributeCoveragePhaseResolver.COVERAGE_THRESHOLD * 100)
        val numOfProductsWithAllAttributes = 100 - numOfProductsWithMissingKeyAttributes
        testUtil.createProductsWithAllAttributes(count = numOfProductsWithAllAttributes.toInt(), brand = fairePlusBrand)
        testUtil.createProductsWithGtinButMissingKeyAttributes(count = numOfProductsWithMissingKeyAttributes.toInt(), brand = fairePlusBrand)

        assertThat(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)).isNotNull()
    }

    @Test
    fun `should not return banner when brand is still in GTIN phase`() {
        // Create products without GTIN
        // This keeps the brand in MISSING_GTIN phase, not MISSING_KEY_ATTRIBUTES
        testUtil.createProductsWithMissingGtin(count = 10, brand = fairePlusBrand)

        assertThat(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)).isNull()
    }

    @Test
    fun `should not return banner when brand has completed all phases`() {
        // Create products with all attributes filled in
        testUtil.createProductsWithAllAttributes(count = 10, brand = fairePlusBrand)

        assertThat(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)).isNull()
    }

    @Test
    fun `banner data is localized correctly`() {
        testUtil.createProductsWithGtinButMissingKeyAttributes(count = 10, brand = fairePlusBrand)
        brandUserTester.setLocale(FRENCH)

        with(brandUserTester.getBannerOfName(TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)!!) {
            assertThat(title).isEqualTo(
                stringTranslator.get(
                    FRENCH,
                    "brand_homepage_banners.many_product_options_missing_key_attributes.title",
                ),
            )
            assertThat(bodyText).isEqualTo(
                stringTranslator.get(
                    FRENCH,
                    "brand_homepage_banners.many_product_options_missing_key_attributes.body_text",
                ),
            )
            assertThat(cta).isEqualTo(
                stringTranslator.get(
                    FRENCH,
                    "brand_homepage_banners.many_product_options_missing_key_attributes.cta",
                ),
            )
        }
    }
}
