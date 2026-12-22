package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbAccountUserTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.CartsBrandCartCollaboratorLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsBrandCartCollaboratorLoaderTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandCartCollaboratorLoader: CartsBrandCartCollaboratorLoader

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandTokens: List<Token<BRAND>>
    private lateinit var userTokens: List<Token<USER>>

    private lateinit var cartTokens: List<Token<CART>>
    private lateinit var brandCartTokens: List<Token<BRAND_CART>>
    private lateinit var retailerTokens: List<Token<RETAILER>>

    @BeforeEach
    fun setup() {
        val user1Tester = retailerUserTesterFactory.create(
            firstName = "Minkyu",
            lastName = "Lee",
        )
        val user2Tester = retailerUserTesterFactory.createSubUser(
            firstName = "William",
            lastName = "Wang",
            retailerToken = user1Tester.retailerToken,
            cartToken = user1Tester.cartToken,
        )

        val brand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)

        val brand1Product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand1.token)
        val brand2Product = testSetupHelper.publishProduct(unitMultiplier = 10L, brandToken = brand2.token)

        val brand1ProductOption = testSetupHelper.createProductOption(productToken = brand1Product.token)
        val brand2productOption = testSetupHelper.createProductOption(productToken = brand2Product.token)

        user1Tester.addToCart(brand1Product, brand1ProductOption, 30L)
        user2Tester.addToCart(brand1Product, brand1ProductOption, 10L)
        user2Tester.addToCart(brand2Product, brand2productOption, 30L)

        cartTokens = listOf(user1Tester.cartToken, user2Tester.cartToken)
        brandTokens = listOf(brand1.token, brand2.token)
        brandCartTokens = listOf(
            user1Tester.getBrandCartToken(brand1.token),
            user2Tester.getBrandCartToken(brand2.token),
        )
        userTokens = listOf(user1Tester.userToken, user2Tester.userToken)
        retailerTokens = listOf(user1Tester.retailerToken, user2Tester.retailerToken)
    }

    @Test
    fun `data loader returns correct collaborators`() {
        var collaborators = brandCartCollaboratorLoader.loadCartCollaborators(cartTokens[0], listOf(brandTokens[0]))
        assertThat(collaborators.map { it.collaboratorName }).containsExactlyInAnyOrder(
            "Minkyu Lee",
            "William Wang",
        )

        collaborators = brandCartCollaboratorLoader.loadCartCollaborators(cartTokens[1], listOf(brandTokens[1]))
        assertThat(collaborators.single().collaboratorName).isEqualTo("William Wang")
        assertThat(collaborators.single().collaboratorFirstName).isEqualTo("William")

        deactivateAccountUser(userTokens[1])

        collaborators = brandCartCollaboratorLoader.loadCartCollaborators(cartTokens[0], listOf(brandTokens[0]))
        assertThat(collaborators.single().collaboratorName).isEqualTo("Minkyu Lee")
    }

    private fun deactivateAccountUser(userToken: Token<USER>) {
        val accountUserToken = transactor.callReplicaReadOnly { session ->
            session.withoutIndexChecking {
                session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
                    addEq(accountUsers.userToken, userToken)
                    project(accountUsers.token)
                }.uniqueResult()!!
            }
        }
        testSetupHelper.deactivateAccountUser(accountUserToken)
    }
}
