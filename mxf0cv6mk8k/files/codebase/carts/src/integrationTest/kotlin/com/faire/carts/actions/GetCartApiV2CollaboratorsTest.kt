package com.faire.carts.actions

import com.faire.app.AppHeaders
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.proto.carts.BrandCartV2
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2CollaboratorsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var brand2: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var product2: ProductEvent
    private lateinit var productFromBrand2: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var productOption2: ProductOptionEvent
    private lateinit var productOptionFromBrand2: ProductOptionEvent

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        brand2 = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
        product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption2 = testSetupHelper.createProductOption(productToken = product.token)
        productFromBrand2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        productOptionFromBrand2 = testSetupHelper.createProductOption(productToken = productFromBrand2.token)
    }

    @Test
    fun `review event is populated in get cart request`() {
        val retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUser.retailerToken,
            cartToken = retailerUser.cartToken,
            firstName = "Sub",
            lastName = "User",
        )
        retailerSubUser.addToCart(product, productOption, 30)

        retailerSubUser.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(retailerUser.accountUserToken.id),
                brandTokens = listOf(brand.token.id),
            ),
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(reviewInfo!!.status).isEqualTo(BrandCartV2.ReviewStatus.NEEDS_REVIEW)
            assertThat(reviewInfo!!.requestedBy).isEqualTo("Sub")
        }
    }

    @Test
    @RunJobs
    fun `return collaborators info when the request is from web and retailer has no sub users`() {
        retailerUser.addToCart(product, productOption)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(collaborationInfo!!.totalCollaboratorCount).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `return collaborators info when the request is from iOS and retailer has sub users`() {
        retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUser.retailerToken,
            cartToken = retailerUser.cartToken,
            firstName = "Sub",
            lastName = "User",
        )
        retailerUser.addToCart(product, productOption)

        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(AppHeaders.APP_OS to AppHeaders.APP_OS_IOS),
        ) {
            val collaboratorInfo = retailerUser.getCart().brandCarts.single().collaborationInfo!!
            assertThat(collaboratorInfo.totalCollaboratorCount).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `collaboration info is populated in get cart request`() {
        val retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUser.retailerToken,
            cartToken = retailerUser.cartToken,
            firstName = "Sub",
            lastName = "User",
        )
        retailerSubUser.addToCart(product, productOption)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(collaborationInfo!!.totalCollaboratorCount).isEqualTo(1)
            assertThat(collaborationInfo!!.primaryCartCollaborator!!.fullName).isEqualTo("Sub User")
            assertThat(collaborationInfo!!.primaryCartCollaborator!!.firstName).isEqualTo("Sub")
            assertThat(collaborationInfo!!.primaryCartCollaborator!!.profileImage).isNull()
        }

        clock.advance(1, TimeUnit.SECONDS)
        retailerUser.addToCart(product2, productOption2)

        with(retailerSubUser.getCart().brandCarts.single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(collaborationInfo!!.totalCollaboratorCount).isEqualTo(2)
            assertThat(collaborationInfo!!.primaryCartCollaborator!!.fullName).isEqualTo("Sub User")
            assertThat(collaborationInfo!!.primaryCartCollaborator!!.firstName).isEqualTo("Sub")
            assertThat(collaborationInfo!!.primaryCartCollaborator!!.profileImage).isNull()
        }
    }

    @Test
    @RunJobs
    fun `owner and collaborator add different brands to the cart`() {
        retailerUser.addToCart(product, productOption)
        val retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUser.retailerToken,
            cartToken = retailerUser.cartToken,
            firstName = "Sub",
            lastName = "User",
        )
        retailerSubUser.addToCart(productFromBrand2, productOptionFromBrand2)

        val brandCarts = retailerUser.getCart().brandCarts
        with(brandCarts.single { it.brandToken == brand.token.id }.collaborationInfo!!) { // owner
            assertThat(totalCollaboratorCount).isEqualTo(1)
            assertThat(primaryCartCollaborator!!.fullName).isEqualTo("Test User")
        }

        with(brandCarts.single { it.brandToken == brand2.token.id }.collaborationInfo!!) { // collaborator
            assertThat(totalCollaboratorCount).isEqualTo(1)
            assertThat(primaryCartCollaborator!!.fullName).isEqualTo("Sub User")
        }
    }

    @Test
    @RunJobs
    fun `secondary collaborator info is populated`() {
        retailerUser.addToCart(product, productOption)

        // Ensure retailer sub user is created after retailer owner user
        clock.advance(10, TimeUnit.MINUTES)

        val retailerSubUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerUser.retailerToken,
            cartToken = retailerUser.cartToken,
            firstName = "Sub",
            lastName = "User",
        )
        retailerSubUser.addToCart(product, productOption)

        val brandCarts = retailerUser.getCart().brandCarts
        with(brandCarts.single { it.brandToken == brand.token.id }.collaborationInfo!!) {
            assertThat(totalCollaboratorCount).isEqualTo(2)
            assertThat(primaryCartCollaborator!!.fullName).isEqualTo("Test User")
            assertThat(primaryCartCollaborator!!.userToken).isEqualTo(retailerUser.userToken.id)
            assertThat(secondaryCartCollaborator!!.fullName).isEqualTo("Sub User")
            assertThat(secondaryCartCollaborator!!.userToken).isEqualTo(retailerSubUser.userToken.id)
        }
    }
}
