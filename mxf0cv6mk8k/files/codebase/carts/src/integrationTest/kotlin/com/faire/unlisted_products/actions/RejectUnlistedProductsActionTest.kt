package com.faire.unlisted_products.actions

import com.faire.api.isBadRequest
import com.faire.api.isUnauthorized
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.UnlistedProduct.State.CREATED
import com.faire.carts.proto.UnlistedProduct.State.ORDERED
import com.faire.carts.proto.UnlistedProduct.State.REJECTED
import com.faire.common.Token
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.RunJobs
import com.faire.unlisted_products.UnlistedProductsTestHelper
import com.faire.unlisted_products.UnlistedProductsUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class RejectUnlistedProductsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var unlistedProductsUserTesterFactory: UnlistedProductsUserTester.Factory

    @Inject
    private lateinit var testHelper: UnlistedProductsTestHelper

    private lateinit var brandUser: UnlistedProductsUserTester
    private lateinit var retailerUser: UnlistedProductsUserTester

    @BeforeEach
    fun setup() {
        brandUser = unlistedProductsUserTesterFactory.createBrand()
        retailerUser = unlistedProductsUserTesterFactory.createRetailer()
    }

    @Test
    fun `throws if any of the unlisted product does not belong to the current brand session token`() {
        val unlistedProducts = testHelper.createUnlistedProducts(
            count = 2,
            brandToken = brandUser.getBrandToken(),
        )

        val randomBrandUnlistedProducts = testHelper.createUnlistedProducts(
            count = 1,
            brandToken = Token.generate(),
        )

        assertThatThrownBy {
            brandUser.rejectUnlistedProducts(
                unlistedProducts = unlistedProducts + randomBrandUnlistedProducts,
            )
        }.isUnauthorized()
    }

    @Test
    @RunJobs
    fun `only ORDERED unlisted product will be rejected`() {
        // ORDERED unlisted products
        val cartTokenOrdered = testHelper.createCart(retailerUser.getRetailerToken())
        val createdForOrder = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartTokenOrdered,
            brandToken = brandUser.getBrandToken(),
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 2,
                cartToken = cartTokenOrdered,
                brandToken = brandUser.getBrandToken(),
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        // Order the unlisted products, which associates them to a brand order and moves them to ORDERED state
        val brandOrder = retailerUser.orderUnlistedProducts(createdForOrder.unlistedProducts)
        val orderedUnlistedProducts = createdForOrder.copy(
            unlistedProducts = createdForOrder.unlistedProducts.map {
                it.copy(brandOrderToken = brandOrder.token.id)
            },
        )

        // CREATED unlisted products
        val cartTokenCreated = testHelper.createCart(retailerUser.getRetailerToken())
        val createdUnlistedProducts = retailerUser.createOrUpdateUnlistedProducts(
            cartToken = cartTokenCreated,
            brandToken = brandUser.getBrandToken(),
            unlistedProducts = testHelper.createUnlistedProducts(
                count = 2,
                cartToken = cartTokenCreated,
                brandToken = brandUser.getBrandToken(),
                retailerToken = retailerUser.getRetailerToken(),
            ),
        )

        testHelper.assertUnlistedProductsState(createdUnlistedProducts.unlistedProducts.map { it.token!!.toToken() }, CREATED)
        testHelper.assertUnlistedProductsState(orderedUnlistedProducts.unlistedProducts.map { it.token!!.toToken() }, ORDERED)

        assertThatThrownBy {
            brandUser.rejectUnlistedProducts(
                unlistedProducts = createdUnlistedProducts.unlistedProducts + orderedUnlistedProducts.unlistedProducts,
            )
        }.isBadRequest("Unlisted product must be in state ORDERED to be rejected")

        // should still be in CREATED state
        testHelper.assertUnlistedProductsState(createdUnlistedProducts.unlistedProducts.map { it.token!!.toToken() }, CREATED)

        // only the ORDERED unlisted products will be rejected
        val rejectOrderedResult = brandUser.rejectUnlistedProducts(
            unlistedProducts = orderedUnlistedProducts.unlistedProducts,
        )

        // all the requested unlisted products should be returned
        assertThat(rejectOrderedResult.unlistedProducts.map { it.token }).containsExactlyInAnyOrderElementsOf(
            orderedUnlistedProducts.unlistedProducts.map { it.token },
        )

        // the ORDERED unlisted products should be in REJECTED state
        testHelper.assertUnlistedProductsState(orderedUnlistedProducts.unlistedProducts.map { it.token!!.toToken() }, REJECTED)
    }
}
