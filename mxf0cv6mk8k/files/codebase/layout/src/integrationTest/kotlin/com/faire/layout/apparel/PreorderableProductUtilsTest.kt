package com.faire.layout.apparel

import com.faire.brand.createShopPreferences
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderableProductUtilsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var preorderableProductUtils: PreorderableProductUtils

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private val adminUser = PreorderableProductUtilsUser(
        isAdmin = true,
        isEmployee = true,
        isIdentityConfirmedRetailer = false,
        emailAddress = null,
        brandToken = null,
        retailerToken = null,
    )

    private val retailerUser = PreorderableProductUtilsUser(
        isAdmin = false,
        isEmployee = false,
        isIdentityConfirmedRetailer = true,
        emailAddress = "someretailer@store.com",
        brandToken = null,
        retailerToken = Token.generate(),
    )

    private val unconfirmedRetailerUser = PreorderableProductUtilsUser(
        isAdmin = false,
        isEmployee = false,
        isIdentityConfirmedRetailer = false,
        emailAddress = "unconfirmedretailer@store.com",
        brandToken = null,
        retailerToken = Token.generate(),
    )

    @Test
    fun `if brand does not hide preorders, every retailer can see them`() {
        val brand = testSetupHelper.createBrand()
        serviceEventFixture.createShopPreferences(brand.token, hidePreorderableProducts = false)

        checkPreorderableProductVisibility(brand.token, adminUser, true)
        checkPreorderableProductVisibility(brand.token, retailerUser, true)
        checkPreorderableProductVisibility(brand.token, unconfirmedRetailerUser, true)
    }

    @Test
    fun `if brand does hide preorders, only verified retailers or crm retailers can see`() {
        val nullBrand = testSetupHelper.createBrand()
        val hideBrand = testSetupHelper.createBrand()
        serviceEventFixture.createShopPreferences(hideBrand.token, hidePreorderableProducts = true)

        checkPreorderableProductVisibility(nullBrand.token, adminUser, true)
        checkPreorderableProductVisibility(nullBrand.token, retailerUser, true)
        checkPreorderableProductVisibility(nullBrand.token, unconfirmedRetailerUser, false)

        checkPreorderableProductVisibility(hideBrand.token, adminUser, true)
        checkPreorderableProductVisibility(hideBrand.token, retailerUser, true)
        checkPreorderableProductVisibility(hideBrand.token, unconfirmedRetailerUser, false)

        testSetupHelper.createBrandCustomer(
            nullBrand.token,
            unconfirmedRetailerUser.emailAddress!!,
        )

        testSetupHelper.createBrandCustomer(
            hideBrand.token,
            unconfirmedRetailerUser.emailAddress!!,
        )

        checkPreorderableProductVisibility(nullBrand.token, adminUser, true)
        checkPreorderableProductVisibility(nullBrand.token, retailerUser, true)
        checkPreorderableProductVisibility(nullBrand.token, unconfirmedRetailerUser, true)

        checkPreorderableProductVisibility(hideBrand.token, adminUser, true)
        checkPreorderableProductVisibility(hideBrand.token, retailerUser, true)
        checkPreorderableProductVisibility(hideBrand.token, unconfirmedRetailerUser, true)
    }

    private fun checkPreorderableProductVisibility(
        brandToken: Token<BRAND>,
        user: PreorderableProductUtilsUser,
        expected: Boolean,
    ) {
        actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
            assertThat(
                preorderableProductUtils.currentSessionCanViewPreorderableProducts(user, brandToken.id),
            ).isEqualTo(expected)

            assertThat(
                preorderableProductUtils.currentSessionCanViewPreorderableProducts(user, listOf(brandToken)),
            ).isEqualTo(mapOf(brandToken to expected))
        }
    }
}
