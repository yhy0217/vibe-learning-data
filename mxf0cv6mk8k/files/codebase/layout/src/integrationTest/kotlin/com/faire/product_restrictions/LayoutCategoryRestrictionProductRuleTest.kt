package com.faire.product_restrictions

import com.faire.address.Country
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_AMSTERDAM_IP
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_PARIS_IP
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandRestrictedProductExemption
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import com.faire.restricted_products.RestrictedProductType
import com.faire.restricted_products.TaxonomyRestrictionFixtures
import com.faire.restricted_products.rules.ProductRestrictionType
import com.faire.taxonomy.TaxonomyTypeEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_RESTRICTIONS)
internal class LayoutCategoryRestrictionProductRuleTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var productRuleUtils: LayoutProductRuleUtils

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    private lateinit var taxonomyRestrictedRetailerUser: RetailerUserTester
    private lateinit var noRestrictionsRetailerUser: RetailerUserTester
    private lateinit var anonymousUserTester: AnonymousUserTester
    private lateinit var taxonomyRestrictedProduct: LayoutProduct
    private lateinit var layoutProducts: List<LayoutProduct>
    private lateinit var productBrandsByToken: Map<String, LayoutBrand>
    private lateinit var teaTaxonomyType: TaxonomyTypeEvent

    @Inject
    private lateinit var taxonomyRestrictionFixtures: TaxonomyRestrictionFixtures

    @BeforeEach
    fun setUp() {
        teaTaxonomyType = testSetupHelper.createTaxonomyType("British Tea")
        testSetupHelper.createTaxonomyType("Flour")

        // add retailer taxonomy restrictions
        // France does not take in any fancy tea except British ones
        taxonomyRestrictionFixtures.createTaxonomyRestriction(
            taxonomyToken = teaTaxonomyType.token.id,
            taxonomyName = "British Tea",
            country = Country.FRA,
            feeMinor = 85_00L,
            feeCurrency = CurrencyUnit.EUR,
            restrictedProductType = RestrictedProductType.FOOD,
            exemptedCountries = listOf(Country.GBR),
            isBlocked = true,
        )

        val brands = listOf(Country.GBR, Country.FRA, Country.ESP).map { country ->
            testSetupHelper.createBrand(name = country.name, shipsFromCountry = country)
        }
        val taxonomyRestrictedProductBrandToken = brands.firstOrNull {
            it.shipsFromCountry == Country.ESP
        }!!.token
        val spanishExemptedBrand = testSetupHelper.createBrand(
            name = "Spanish Exempted Brand",
            shipsFromCountry = Country.ESP,
        )

        testSetupHelper.createBrandRestrictedProductExemption(
            brandToken = spanishExemptedBrand.token,
            exemptionType = BrandRestrictedProductExemption.Type.CATEGORY_RESTRICTION,
            exemptionStatus = BrandRestrictedProductExemption.Status.ACTIVE,
        )

        val products = (brands + spanishExemptedBrand).flatMap { brand ->
            listOf(
                testSetupHelper.createProductForBrand(brand.token, taxonomyType = teaTaxonomyType.name),
                testSetupHelper.createProductForBrand(brand.token, taxonomyType = "Flour"),
                // only draft products can have a null taxonomy type
                testSetupHelper.createProductForBrand(brand.token, lifecycleState = Product.LifecycleState.UNPUBLISHED),
            )
        }
        layoutProducts = products.map { testSetupHelper.getLayoutProduct(it) }

        taxonomyRestrictedProduct = testSetupHelper.getLayoutProduct(
            products.firstOrNull { product ->
                product.taxonomyTypeToken == teaTaxonomyType.token && product.brandToken == taxonomyRestrictedProductBrandToken
            }!!,
        )

        anonymousUserTester = anonymousUserTesterFactory.create()
        taxonomyRestrictedRetailerUser = retailerUserTesterFactory.create(country = Country.FRA)
        noRestrictionsRetailerUser = retailerUserTesterFactory.create(country = Country.USA)
        productBrandsByToken = brands.associate { it.token.id to testSetupHelper.getLayoutBrand(it) }
    }

    @Test
    fun `early exit case - all brands are exempt`() {
        for (brand in productBrandsByToken.values) {
            testSetupHelper.createBrandRestrictedProductExemption(
                brandToken = brand.token!!.toToken<BRAND>(),
                exemptionType = BrandRestrictedProductExemption.Type.CATEGORY_RESTRICTION,
                exemptionStatus = BrandRestrictedProductExemption.Status.ACTIVE,
            )
        }

        anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_PARIS_IP) {
            anonymousUserTester.inSession {
                productRuleUtils.assertRule(
                    ProductRestrictionType.CATEGORY,
                    layoutProducts,
                    productBrandsByToken,
                    expectedProducts = layoutProducts,
                )
            }
        }
        anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_AMSTERDAM_IP) {
            anonymousUserTester.inSession {
                productRuleUtils.assertRule(
                    ProductRestrictionType.CATEGORY,
                    layoutProducts,
                    productBrandsByToken,
                    expectedProducts = layoutProducts,
                )
            }
        }
        noRestrictionsRetailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.CATEGORY,
                layoutProducts,
                productBrandsByToken,
                expectedProducts = layoutProducts,
            )
        }
        taxonomyRestrictedRetailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.CATEGORY,
                layoutProducts,
                productBrandsByToken,
                expectedProducts = layoutProducts,
            )
        }
    }

    @Test
    fun `products are filtered from taxonomy restricted users when in list of restricted countries`() {
        // add retailer taxonomy restrictions
        // France does not take in any fancy tea from Spain
        taxonomyRestrictionFixtures.createTaxonomyRestriction(
            taxonomyToken = teaTaxonomyType.token.id,
            taxonomyName = "British Tea",
            country = Country.FRA,
            feeMinor = 85_00L,
            feeCurrency = CurrencyUnit.EUR,
            restrictedProductType = RestrictedProductType.FOOD,
            restrictedCountries = listOf(Country.ESP),
            isBlocked = true,
        )
        anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_PARIS_IP) {
            anonymousUserTester.inSession {
                productRuleUtils.assertRule(
                    ProductRestrictionType.CATEGORY,
                    layoutProducts,
                    productBrandsByToken,
                    expectedProducts = layoutProducts - taxonomyRestrictedProduct,
                )
            }
        }
        anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_AMSTERDAM_IP) {
            anonymousUserTester.inSession {
                productRuleUtils.assertRule(
                    ProductRestrictionType.CATEGORY,
                    layoutProducts,
                    productBrandsByToken,
                    expectedProducts = layoutProducts,
                )
            }
        }
        noRestrictionsRetailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.CATEGORY,
                layoutProducts,
                productBrandsByToken,
                expectedProducts = layoutProducts,
            )
        }
        taxonomyRestrictedRetailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.CATEGORY,
                layoutProducts,
                productBrandsByToken,
                expectedProducts = layoutProducts - taxonomyRestrictedProduct,
            )
        }
    }

    @Test
    fun `products are filtered from taxonomy restricted users`() {
        anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_PARIS_IP) {
            anonymousUserTester.inSession {
                productRuleUtils.assertRule(
                    ProductRestrictionType.CATEGORY,
                    layoutProducts,
                    productBrandsByToken,
                    expectedProducts = layoutProducts - taxonomyRestrictedProduct,
                )
            }
        }
        anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_AMSTERDAM_IP) {
            anonymousUserTester.inSession {
                productRuleUtils.assertRule(
                    ProductRestrictionType.CATEGORY,
                    layoutProducts,
                    productBrandsByToken,
                    expectedProducts = layoutProducts,
                )
            }
        }
        noRestrictionsRetailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.CATEGORY,
                layoutProducts,
                productBrandsByToken,
                expectedProducts = layoutProducts,
            )
        }
        taxonomyRestrictedRetailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.CATEGORY,
                layoutProducts,
                productBrandsByToken,
                expectedProducts = layoutProducts - taxonomyRestrictedProduct,
            )
        }
    }
}
