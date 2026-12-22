package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbShopPreferencesTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.search.filters.products.PreorderableProductUtils
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ShopPreferencesEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var preorderableProductUtils: PreorderableProductUtils

    private val adminUser = PreorderableProductUtils.PreorderableProductUtilsUser(
        isAdmin = true,
        isEmployee = true,
        isIdentityConfirmedRetailer = false,
        emailAddress = null,
        brandToken = null,
        retailerToken = null,
    )

    private val retailerUser = PreorderableProductUtils.PreorderableProductUtilsUser(
        isAdmin = false,
        isEmployee = false,
        isIdentityConfirmedRetailer = true,
        emailAddress = "someretailer@store.com",
        brandToken = null,
        retailerToken = Token.generate(),
    )

    private val unconfirmedRetailerUser = PreorderableProductUtils.PreorderableProductUtilsUser(
        isAdmin = false,
        isEmployee = false,
        isIdentityConfirmedRetailer = false,
        emailAddress = "unconfirmedretailer@store.com",
        brandToken = null,
        retailerToken = Token.generate(),
    )

    @Test
    fun `upserting shop preferences works correctly`() {
        val brandToken = Token.generate<BRAND>()

        transactor.callReplicaReadOnly { session ->
            val dbShopPreferences = session.createYawnCriteria(DbShopPreferencesTable) { shopPrefs ->
                addEq(shopPrefs.brandToken, brandToken)
            }
                .uniqueResult()

            assertThat(dbShopPreferences).isNull()
        }

        testSetupHelper.updateShopPreferences(
            brandToken = brandToken,
            hidePreorderableProducts = false,
            shouldShowVerticalImagery = false,
        )

        transactor.callReplicaReadOnly { session ->
            val dbShopPreferences = session.createYawnCriteria(DbShopPreferencesTable) { shopPrefs ->
                addEq(shopPrefs.brandToken, brandToken)
            }
                .uniqueResult()!!

            assertThat(dbShopPreferences.hidePreorderableProducts).isFalse()
            assertThat(dbShopPreferences.shouldShowVerticalImagery).isFalse()
        }

        testSetupHelper.updateShopPreferences(
            brandToken = brandToken,
            hidePreorderableProducts = true,
            shouldShowVerticalImagery = true,
        )

        transactor.callReplicaReadOnly { session ->
            val dbShopPreferences = session.createYawnCriteria(DbShopPreferencesTable) { shopPrefs ->
                addEq(shopPrefs.brandToken, brandToken)
            }
                .uniqueResult()!!

            assertThat(dbShopPreferences.hidePreorderableProducts).isTrue()
            assertThat(dbShopPreferences.shouldShowVerticalImagery).isTrue()
        }
    }

    @Test
    fun `if brand does not hide preorders, every retailer can see them`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.updateShopPreferences(brand.token, false)

        checkPreorderableProductVisibility(brand.token, adminUser, true)
        checkPreorderableProductVisibility(brand.token, retailerUser, true)
        checkPreorderableProductVisibility(brand.token, unconfirmedRetailerUser, true)
    }

    @Test
    fun `if brand does hide preorders, only verified retailers or crm retailers can see`() {
        val nullBrand = testSetupHelper.createBrand()
        val hideBrand = testSetupHelper.createBrand()
        testSetupHelper.updateShopPreferences(hideBrand.token, true)

        checkPreorderableProductVisibility(nullBrand.token, adminUser, true)
        checkPreorderableProductVisibility(nullBrand.token, retailerUser, true)
        checkPreorderableProductVisibility(nullBrand.token, unconfirmedRetailerUser, false)

        checkPreorderableProductVisibility(hideBrand.token, adminUser, true)
        checkPreorderableProductVisibility(hideBrand.token, retailerUser, true)
        checkPreorderableProductVisibility(hideBrand.token, unconfirmedRetailerUser, false)

        testSetupHelper.createBrandCustomer(
            brandToken = nullBrand.token,
            emailAddress = unconfirmedRetailerUser.emailAddress!!,
        )

        testSetupHelper.createBrandCustomer(
            brandToken = hideBrand.token,
            emailAddress = unconfirmedRetailerUser.emailAddress!!,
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
        user: PreorderableProductUtils.PreorderableProductUtilsUser,
        expected: Boolean,
    ) {
        assertThat(
            preorderableProductUtils.currentSessionCanViewPreorderableProducts(user, brandToken.id),
        ).isEqualTo(expected)

        assertThat(
            preorderableProductUtils.currentSessionCanViewPreorderableProducts(user, listOf(brandToken)),
        ).isEqualTo(mapOf(brandToken to expected))
    }
}
