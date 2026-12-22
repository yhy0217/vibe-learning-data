package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.carts.GetBrandCartsCollaboratorsRequest
import com.faire.proto.data.CartCollaborator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class GetBrandCartsCollaboratorsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var retailerSubUser: RetailerUserTester

    private lateinit var brand: BrandEvent
    private lateinit var brand2: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var product2: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var productOption2: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUser.retailerToken,
            cartToken = retailerUser.cartToken,
            firstName = "Sub",
            lastName = "User",
        )

        brand = testSetupHelper.createBrand()
        brand2 = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
        productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
    }

    @Test
    @RunJobs
    fun `get cart collaborator with missing identifying info`() {
        assertThatThrownBy {
            retailerUser.getBrandCartsCollaborators(GetBrandCartsCollaboratorsRequest(brandTokens = listOf("b_123")))
        }.isBadRequest()

        assertThatThrownBy {
            retailerUser.getBrandCartsCollaborators(GetBrandCartsCollaboratorsRequest(cartToken = "c_123"))
        }.isBadRequest()
    }

    @Test
    @RunJobs
    fun `returns a map of brand cart tokens to collaborators`() {
        retailerUser.addToCart(product, productOption)
        clock.advance(1, TimeUnit.HOURS)

        retailerSubUser.addToCart(product, productOption)
        clock.advance(1, TimeUnit.HOURS)

        retailerSubUser.addToCart(product2, productOption2)

        val brandCartToken1 = retailerUser.getBrandCartToken(brand.token).id
        val brandCartToken2 = retailerUser.getBrandCartToken(brand2.token).id

        val singleBrandResponse1 = retailerUser.getBrandCartsCollaborators(
            request = GetBrandCartsCollaboratorsRequest(cartToken = retailerUser.cartToken.id, brandTokens = listOf(brand.token.id)),
        )

        with(singleBrandResponse1.cartCollaboratorsByBrandCartToken.single()) {
            assertThat(brandCartToken).isEqualTo(brandCartToken1)
            assertThat(collaborators).containsExactly(
                getCartCollaborator(retailerUser, brandCartToken1),
                getCartCollaborator(retailerSubUser, brandCartToken1),
            )
        }

        val singleBrandResponse2 = retailerUser.getBrandCartsCollaborators(
            request = GetBrandCartsCollaboratorsRequest(cartToken = retailerUser.cartToken.id, brandTokens = listOf(brand2.token.id)),
        )

        with(singleBrandResponse2.cartCollaboratorsByBrandCartToken.single()) {
            assertThat(brandCartToken).isEqualTo(brandCartToken2)
            assertThat(collaborators).containsExactly(getCartCollaborator(retailerSubUser, brandCartToken2))
        }

        val multiBrandResponse = retailerUser.getBrandCartsCollaborators(
            request = GetBrandCartsCollaboratorsRequest(cartToken = retailerUser.cartToken.id, brandTokens = listOf(brand.token.id, brand2.token.id)),
        )

        assertThat(multiBrandResponse.cartCollaboratorsByBrandCartToken).hasSize(2)
        with(singleBrandResponse1.cartCollaboratorsByBrandCartToken.single { it.brandCartToken == brandCartToken1 }) {
            assertThat(collaborators).containsExactly(
                getCartCollaborator(retailerUser, brandCartToken1),
                getCartCollaborator(retailerSubUser, brandCartToken1),
            )
        }
        with(multiBrandResponse.cartCollaboratorsByBrandCartToken.single { it.brandCartToken == brandCartToken2 }) {
            assertThat(collaborators).containsExactly(getCartCollaborator(retailerSubUser, brandCartToken2))
        }
    }

    private fun getCartCollaborator(retailerUserTester: RetailerUserTester, brandCartToken: String): CartCollaborator {
        return CartCollaborator(
            firstName = retailerUserTester.getBasicUser().firstName,
            fullName = retailerUserTester.getBasicUser().firstName + " " + retailerUserTester.getBasicUser().lastName,
            userToken = retailerUserTester.userToken.id,
            profileImage = retailerUserTester.getBasicUser().profileImage,
            brandCartToken = brandCartToken,
        )
    }
}
