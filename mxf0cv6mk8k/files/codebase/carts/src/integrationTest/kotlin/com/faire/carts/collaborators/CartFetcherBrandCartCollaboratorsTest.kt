package com.faire.carts.collaborators

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CartCollaborator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartFetcherBrandCartCollaboratorsTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerOwner: RetailerUserTester
    private lateinit var retailerSubUser1: RetailerUserTester
    private lateinit var retailerSubUser2: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerOwner = retailerUserTesterFactory.create(
            firstName = "Gregory",
            lastName = "Ketchup",
            profileImageUrl = "https://cdn.faire.com/fastly/greg.png",
        )
        retailerSubUser1 = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwner.retailerToken,
            cartToken = retailerOwner.cartToken,
            firstName = "Kyle",
            lastName = "Mustard",
            profileImageUrl = "https://cdn.faire.com/fastly/kyle.png",
        )
        retailerSubUser2 = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwner.retailerToken,
            cartToken = retailerOwner.cartToken,
            firstName = "Anastasia",
            lastName = "Relish",
            profileImageUrl = "https://cdn.faire.com/fastly/ana.png",
        )

        val brand = testSetupHelper.createBrand()
        retailerOwner.addToCart(productBuilderProvider.get().build(brand))
        retailerSubUser1.addToCart(productBuilderProvider.get().build(brand))
        retailerSubUser2.addToCart(productBuilderProvider.get().build(brand))
        retailerSubUser1.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerOwner.accountUserToken.id),
                brandTokens = listOf(brand.token.id),
            ),
        )
    }

    @Test
    fun `returns cart collaborators`() {
        val brandCart = retailerOwner.getCart().brandCarts.single()
        assertThat(brandCart.collaborators).hasSize(3)
        with(brandCart.getCollaborator(retailerOwner.userToken)) {
            assertThat(fullName).isEqualTo("Gregory Ketchup (You)")
            assertThat(firstName).isEqualTo("Gregory (You)")
            assertThat(profileImage!!.url).isEqualTo("https://cdn.faire.com/fastly/greg.png")
            assertThat(subText).isNull()
            assertThat(brandCartToken).isEqualTo(brandCart.token)
        }
        with(brandCart.getCollaborator(retailerSubUser1.userToken)) {
            assertThat(fullName).isEqualTo("Kyle Mustard")
            assertThat(firstName).isEqualTo("Kyle")
            assertThat(profileImage!!.url).isEqualTo("https://cdn.faire.com/fastly/kyle.png")
            assertThat(subText).isEqualTo("Submitted for checkout")
            assertThat(brandCartToken).isEqualTo(brandCart.token)
        }
        with(brandCart.getCollaborator(retailerSubUser2.userToken)) {
            assertThat(fullName).isEqualTo("Anastasia Relish")
            assertThat(firstName).isEqualTo("Anastasia")
            assertThat(profileImage!!.url).isEqualTo("https://cdn.faire.com/fastly/ana.png")
            assertThat(subText).isNull()
            assertThat(brandCartToken).isEqualTo(brandCart.token)
        }
    }

    @Test
    fun `subtext is still populated for person who requested the cart review`() {
        assertThat(retailerSubUser1.getCart().brandCarts.single().getCollaborator(retailerSubUser1.userToken).subText)
            .isEqualTo("Submitted for checkout")
    }

    @Test
    fun `cart collaborator messaging is localized`() {
        retailerOwner.setLocale(LocaleKey.FRENCH)
        val brandCart = retailerOwner.getCart().brandCarts.single()
        assertThat(brandCart.collaborators).hasSize(3)
        with(brandCart.getCollaborator(retailerOwner.userToken)) {
            assertThat(fullName)
                .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "brand_cart_collaborator.currently_logged_in", "Gregory Ketchup"))
            assertThat(firstName)
                .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "brand_cart_collaborator.currently_logged_in", "Gregory"))
            assertThat(subText).isNull()
        }
        with(brandCart.getCollaborator(retailerSubUser1.userToken)) {
            assertThat(fullName).isEqualTo("Kyle Mustard")
            assertThat(firstName).isEqualTo("Kyle")
            assertThat(subText).isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "cart_filters.filter_section.submitted_for_review"))
        }
        with(brandCart.getCollaborator(retailerSubUser2.userToken)) {
            assertThat(fullName).isEqualTo("Anastasia Relish")
            assertThat(firstName).isEqualTo("Anastasia")
            assertThat(subText).isNull()
        }
    }

    @Test
    fun `cart collaborators are not returned on mobile if retailer does not have subusers`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        retailerUser.addToCart(productBuilderProvider.get().build(brand))

        // Web decides whether or not to display collaborator info
        assertThat(retailerUser.getCart().brandCarts.single().getCollaborator(retailerUser.userToken)).isNotNull()

        actionScopedRequestInformationProvider.asMobileClient {
            assertThat(retailerUser.getCart().brandCarts.single().collaborators).isEmpty()
        }
    }
}

private fun BrandCartV2.getCollaborator(userToken: Token<USER>): CartCollaborator = collaborators.single { it.userToken == userToken.id }
