package com.faire.carts.validators

import com.faire.address.Country
import com.faire.brand.restrictions.CoreBrandRestrictionsSettings.ENFORCE_GEO_RESTRICTIONS_ON_FD_BRAND_251126
import com.faire.brand.restrictions.CoreBrandRestrictionsSettings.ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.product.ProductCountryAvailabilitySetting.ENABLE_BRAND_GEO_BYPASSES_FOR_PRODUCT_RESTRICTIONS_260224
import com.faire.proto.data.BrandCustomer
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_GEO_RESTRICTED_ITEM
import com.faire.proto.data.StateOrProvince
import com.faire.proto.products.ProductGeoRestrictionScope
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class ProductGeoAvailabilityValidatorTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    private lateinit var brandEvent: BrandEvent
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        brandEvent = testSetupHelper.createBrand()
        product = createProduct()
    }

    @Test
    @RunJobs
    fun `product restricted at country level creates cart item issue`() {
        createGeoRestriction(
            product = product,
            country = Country.CAN,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )

        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_ON,
        )

        canadianRetailer.addToCart(product)

        assertProductRemovedFromCart(canadianRetailer, product)
    }

    @Test
    @RunJobs
    fun `product restricted at state level creates cart item issue`() {
        // Create product geo restrictions for BC and Alberta (state-level)
        createGeoRestriction(
            product = product,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_BC,
            restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
        )
        createGeoRestriction(
            product = product,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_AB,
            restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
            version = 2L,
        )

        val bcRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_BC,
        )

        bcRetailer.addToCart(product)
        assertProductRemovedFromCart(bcRetailer, product)

        val ontarioRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_ON,
        )

        ontarioRetailer.addToCart(product)
        assertProductInCart(ontarioRetailer, product)
    }

    @Test
    @RunJobs
    fun `product not restricted for retailer country has no cart item issue`() {
        createGeoRestriction(
            product = product,
            country = Country.CAN,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )

        val usRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
        )

        usRetailer.addToCart(product)
        assertProductInCart(usRetailer, product)
    }

    @Test
    @RunJobs
    fun `inactive product geo restriction does not create cart item issue`() {
        createGeoRestriction(
            product = product,
            country = Country.CAN,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
            isActive = false,
        )

        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
        )

        canadianRetailer.addToCart(product)
        assertProductInCart(canadianRetailer, product)
    }

    @Test
    @RunJobs
    fun `uses best address location for restrictions consistent with brand-level restrictions`() {
        createGeoRestriction(
            product = product,
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_NY,
            restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
        )

        val californiaRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        )

        californiaRetailer.addToCart(product)
        assertProductInCart(californiaRetailer, product)

        val nyRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_NY,
        )

        nyRetailer.addToCart(product)
        assertProductRemovedFromCart(nyRetailer, product)
    }

    @Test
    @RunJobs
    fun `does not create cart item issues for retailer with Faire Direct relationship`() {
        turnOffFaireDirectEnforceGeoRestrictionSettings()

        createGeoRestriction(
            product = product,
            country = Country.CAN,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )

        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
        )

        createFaireDirectRelationship(canadianRetailer)

        canadianRetailer.addToCart(product)
        assertProductInCart(canadianRetailer, product)
    }

    @Test
    @RunJobs
    fun `does not create cart item issues for state restrictions with Faire Direct relationship`() {
        turnOffFaireDirectEnforceGeoRestrictionSettings()

        createGeoRestriction(
            product = product,
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
            restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
        )

        val californiaRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        )

        createFaireDirectRelationship(californiaRetailer)

        californiaRetailer.addToCart(product)
        assertProductInCart(californiaRetailer, product)
    }

    @Test
    @RunJobs
    fun `does not create cart item issues for retailer with implicit Faire Direct relationship`() {
        turnOffFaireDirectEnforceGeoRestrictionSettings()

        createGeoRestriction(
            product = product,
            country = Country.CAN,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )

        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
        )

        createImplicitFaireDirectRelationship(canadianRetailer)

        canadianRetailer.addToCart(product)
        assertProductInCart(canadianRetailer, product)
    }

    @Test
    @RunJobs
    fun `does not create cart item issues for state restrictions with implicit Faire Direct relationship`() {
        turnOffFaireDirectEnforceGeoRestrictionSettings()

        createGeoRestriction(
            product = product,
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
            restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
        )

        val californiaRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        )

        createImplicitFaireDirectRelationship(californiaRetailer)

        californiaRetailer.addToCart(product)
        assertProductInCart(californiaRetailer, product)
    }

    @Test
    @RunJobs
    fun `does not create cart item issues for state restrictions when retailer has previous orders`() {
        val californiaRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        )

        californiaRetailer.checkoutCart(listOf(brandEvent.token))

        createGeoRestriction(
            product = product,
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
            restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
        )

        californiaRetailer.addToCart(product)
        assertProductInCart(californiaRetailer, product)
    }

    @Test
    @RunJobs
    fun `does not create cart item issues for retailer with knowledge graph connection`() {
        createGeoRestriction(
            product = product,
            country = Country.CAN,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )

        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
        )

        createKnowledgeGraphConnection(canadianRetailer)

        canadianRetailer.addToCart(product)
        assertProductInCart(canadianRetailer, product)
    }

    @Test
    @RunJobs
    fun `does not create cart item issues for state restrictions with knowledge graph connection`() {
        createGeoRestriction(
            product = product,
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
            restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
        )

        val californiaRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        )

        createKnowledgeGraphConnection(californiaRetailer)

        californiaRetailer.addToCart(product)
        assertProductInCart(californiaRetailer, product)
    }

    @Test
    @RunJobs
    fun `with bypass setting disabled, Faire Direct relationship does not bypass restriction`() {
        turnOffFaireDirectEnforceGeoRestrictionSettings()
        settingsMutator.writeSingleValue(
            ENABLE_BRAND_GEO_BYPASSES_FOR_PRODUCT_RESTRICTIONS_260224,
            false,
        )

        createGeoRestriction(
            product = product,
            country = Country.CAN,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )

        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
        )

        createFaireDirectRelationship(canadianRetailer)

        canadianRetailer.addToCart(product)

        // Canadian retailer with Faire Direct relationship should have item removed when setting is off
        assertProductRemovedFromCart(canadianRetailer, product)
    }

    @Test
    @RunJobs
    fun `with Faire Direct enforce geo restriction settings enabled, Faire Direct relationship does not bypass restriction`() {
        createGeoRestriction(
            product = product,
            country = Country.CAN,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )

        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
        )

        createFaireDirectRelationship(canadianRetailer)

        canadianRetailer.addToCart(product)

        // Canadian retailer with Faire Direct relationship should have item removed when setting is off
        assertProductRemovedFromCart(canadianRetailer, product)
    }

    @Test
    @RunJobs
    fun `with bypass setting disabled, previous orders do not bypass state-level restriction`() {
        settingsMutator.writeSingleValue(
            ENABLE_BRAND_GEO_BYPASSES_FOR_PRODUCT_RESTRICTIONS_260224,
            false,
        )

        val californiaRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        )

        californiaRetailer.checkoutCart(listOf(brandEvent.token))

        createGeoRestriction(
            product = product,
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
            restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
        )

        californiaRetailer.addToCart(product)

        // Subsequent order should have item removed despite previous order history when setting is off
        assertProductRemovedFromCart(californiaRetailer, product)
    }

    private fun createProduct(): TestSetupProduct {
        return productBuilderProvider.get()
            .setPricesByWholesale(10_00)
            .build(brandEvent)
    }

    private fun createGeoRestriction(
        product: TestSetupProduct,
        country: Country,
        stateOrProvince: StateOrProvince? = null,
        restrictionScope: ProductGeoRestrictionScope,
        isActive: Boolean = true,
        version: Long = 1L,
    ) {
        testSetupHelper.replicateProductGeoRestrictionEvent(
            ProductGeoRestrictionEvent(
                productToken = product.token,
                brandToken = brandEvent.token,
                country = country,
                stateOrProvince = stateOrProvince,
                restrictionScope = restrictionScope,
                isActive = isActive,
                version = version,
            ),
        )
    }

    private fun assertProductInCart(
        retailerUserTester: RetailerUserTester,
        product: TestSetupProduct,
    ) {
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertThat(cartItems).hasSize(1)
            assertThat(cartItems.values.single().productToken).isEqualTo(product.token.id)
            assertThat(removedCartItems).isEmpty()
        }
    }

    private fun assertProductRemovedFromCart(
        retailerUserTester: RetailerUserTester,
        product: TestSetupProduct,
    ) {
        taskRunner.runTask<AutoResolutionTask>()
        with(retailerUserTester.getCart().brandCarts.single()) {
            assertThat(cartItems).isEmpty()
            val removedCartItem = removedCartItems.values.single()
            assertThat(removedCartItem.productToken).isEqualTo(product.token.id)
            val itemUpdate = removedCartItem.itemUpdates.single()
            assertThat(itemUpdate.reason).isEqualTo(PRODUCT_GEO_RESTRICTED_ITEM)
            assertThat(itemUpdate.message).isEqualTo("Not available in your region")
        }
    }

    private fun createFaireDirectRelationship(retailerUserTester: RetailerUserTester) {
        testSetupHelper.createBrandRelationship(
            retailerToken = retailerUserTester.retailerToken,
            brandToken = brandEvent.token,
        )
    }

    private fun createImplicitFaireDirectRelationship(retailerUserTester: RetailerUserTester) {
        testSetupHelper.createBrandCustomer(
            brandToken = brandEvent.token,
            retailerToken = retailerUserTester.retailerToken,
            source = BrandCustomer.Source.UPLOAD,
            lastFaireDirectInviteAt = clock.currentDateTime(),
        )
    }

    private fun createKnowledgeGraphConnection(retailerUserTester: RetailerUserTester) {
        testSetupHelper.addKnowledgeGraphConnection(
            retailerToken = retailerUserTester.retailerToken,
            brandTokens = listOf(brandEvent.token),
        )
    }

    private fun turnOffFaireDirectEnforceGeoRestrictionSettings() {
        settingsMutator.writeSingleValue(ENFORCE_GEO_RESTRICTIONS_ON_FD_RETAILER_251126, false)
        settingsMutator.writeSingleValue(ENFORCE_GEO_RESTRICTIONS_ON_FD_BRAND_251126, false)
    }
}
