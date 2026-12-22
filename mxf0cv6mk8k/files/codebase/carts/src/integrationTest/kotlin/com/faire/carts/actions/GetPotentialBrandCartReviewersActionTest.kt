package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbAccountUserTable
import com.faire.carts.proto.CreateBrandCartReviewRequestEventRequest
import com.faire.carts.proto.GetPotentialBrandCartReviewersRequest
import com.faire.carts.proto.GetPotentialBrandCartReviewersResponse
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.RequestPaginationData
import com.faire.session.SessionsClient
import com.faire.session.SetAccountUserTeamsRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetPotentialBrandCartReviewersActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var sessionsClient: SessionsClient

    private lateinit var retailerOwnerUser: RetailerUserTester
    private lateinit var ownerAccountUserToken: Token<ACCOUNT_USER>

    private lateinit var retailerAdminUser: RetailerUserTester
    private lateinit var adminAccountUserToken: Token<ACCOUNT_USER>

    private lateinit var retailerBuyerUser: RetailerUserTester
    private lateinit var buyerAccountUserToken: Token<ACCOUNT_USER>

    private lateinit var retailerNonBuyerUser: RetailerUserTester

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent
    private lateinit var cartToken: Token<CART>

    @BeforeEach
    fun setup() {
        retailerOwnerUser = retailerUserTesterFactory.create(
            firstName = "Owner",
            lastName = "User",
        )
        ownerAccountUserToken = getAccountUserToken(retailerOwnerUser)

        retailerAdminUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
            firstName = "Admin",
            lastName = "User",
        )
        adminAccountUserToken = getAccountUserToken(retailerAdminUser)

        retailerBuyerUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
            firstName = "Buyer",
            lastName = "User",
        )
        buyerAccountUserToken = getAccountUserToken(retailerBuyerUser)

        retailerNonBuyerUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
            firstName = "Nonbuyer",
            lastName = "User",
        )

        sessionsClient.SetAccountUserTeams().executeBlocking(
            SetAccountUserTeamsRequest(
                accountUserToken = ownerAccountUserToken.id,
                teamEnums = listOf(
                    RetailerTeamConfiguration.RETAILER_OWNER.toTeamEnumProto(),
                    RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
                ),
            ),
        )
        sessionsClient.SetAccountUserTeams().executeBlocking(
            SetAccountUserTeamsRequest(
                accountUserToken = adminAccountUserToken.id,
                teamEnums = listOf(
                    RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto(),
                    RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
                ),
            ),
        )
        sessionsClient.SetAccountUserTeams().executeBlocking(
            SetAccountUserTeamsRequest(
                accountUserToken = buyerAccountUserToken.id,
                teamEnums = listOf(
                    RetailerTeamConfiguration.RETAILER_BUYER.toTeamEnumProto(),
                ),
            ),
        )

        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
        cartToken = retailerNonBuyerUser.addToCart(product, productOption).token!!.toToken()
    }

    @Test
    fun `can get potential reviewers for brand cart`() {
        val response = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(),
        )

        assertThat(response.reviewers).hasSize(3)

        with(response.getPotentialReviewer(ownerAccountUserToken)) {
            assertThat(fullName).isEqualTo("Owner User")
            assertThat(isSelected).isFalse()
            assertThat(profileImage!!.url).isEqualTo("https://cdn.faire.com/fastly/profile_image.png")
        }

        with(response.getPotentialReviewer(adminAccountUserToken)) {
            assertThat(fullName).isEqualTo("Admin User")
            assertThat(isSelected).isFalse()
        }

        with(response.getPotentialReviewer(buyerAccountUserToken)) {
            assertThat(fullName).isEqualTo("Buyer User")
            assertThat(isSelected).isFalse()
        }
    }

    @Test
    fun `can get potential reviewers when they have no profile image`() {
        testSetupHelper.updateUser(retailerOwnerUser.userToken) { userEvent ->
            userEvent.copy(profileImage = null)
        }
        testSetupHelper.updateUser(retailerAdminUser.userToken) { userEvent ->
            userEvent.copy(profileImage = null)
        }
        testSetupHelper.updateUser(retailerBuyerUser.userToken) { userEvent ->
            userEvent.copy(profileImage = null)
        }

        val response = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(),
        )

        assertThat(response.reviewers).hasSize(3)

        with(response.getPotentialReviewer(ownerAccountUserToken)) {
            assertThat(fullName).isEqualTo("Owner User")
            assertThat(profileImage!!.token).isEqualTo("i_oooooooo")
        }

        with(response.getPotentialReviewer(adminAccountUserToken)) {
            assertThat(fullName).isEqualTo("Admin User")
            assertThat(profileImage!!.token).isEqualTo("i_aaaaaaaa")
        }

        with(response.getPotentialReviewer(buyerAccountUserToken)) {
            assertThat(fullName).isEqualTo("Buyer User")
            assertThat(profileImage!!.token).isEqualTo("i_bbbbbbbb")
        }
    }

    @Test
    fun `can get potential reviewers v2 for brand cart`() {
        retailerNonBuyerUser.createBrandCartReviewRequests(
            request = CreateBrandCartReviewRequestEventRequest(
                brandTokens = listOf(brand.token.id),
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(
                    ownerAccountUserToken.id,
                ),
            ),
        )

        val response = retailerNonBuyerUser.getPotentialBrandCartReviewersV2(
            request = GetPotentialBrandCartReviewersRequest(),
        )

        assertThat(response.reviewers).hasSize(3)

        with(response.getPotentialReviewer(ownerAccountUserToken)) {
            assertThat(fullName).isEqualTo("Owner User")
            assertThat(isSelected).isTrue()
        }

        with(response.getPotentialReviewer(adminAccountUserToken)) {
            assertThat(fullName).isEqualTo("Admin User")
            assertThat(isSelected).isFalse()
        }

        with(response.getPotentialReviewer(buyerAccountUserToken)) {
            assertThat(fullName).isEqualTo("Buyer User")
            assertThat(isSelected).isFalse()
        }
    }

    @Test
    fun `get potential reviewers response is sorted and paginated`() {
        var response = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 2),
            ),
        )
        assertThat(response.reviewers.map { it.accountUserToken }).containsExactly(
            adminAccountUserToken.id,
            buyerAccountUserToken.id,
        )
        assertThat(response.paginationData!!.pageCount).isEqualTo(2)

        response = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(
                paginationData = RequestPaginationData(pageNumber = 2, pageSize = 2),
            ),
        )
        assertThat(response.reviewers.map { it.accountUserToken }).containsExactly(
            ownerAccountUserToken.id,
        )
        assertThat(response.paginationData!!.pageCount).isEqualTo(2)

        response = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
            ),
        )
        assertThat(response.reviewers.map { it.accountUserToken }).containsExactly(
            adminAccountUserToken.id,
            buyerAccountUserToken.id,
            ownerAccountUserToken.id,
        )
        assertThat(response.paginationData!!.pageCount).isEqualTo(1)

        retailerNonBuyerUser.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(
                    ownerAccountUserToken.id,
                    buyerAccountUserToken.id,
                ),
            ),
        )

        // Previously selected reviewers should be at the top of the list
        response = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
            ),
        )
        assertThat(response.reviewers.map { it.accountUserToken }).containsExactly(
            buyerAccountUserToken.id,
            ownerAccountUserToken.id,
            adminAccountUserToken.id,
        )
        assertThat(response.paginationData!!.pageCount).isEqualTo(1)
    }

    @Test
    fun `potential reviewers are auto selected if previously requested for review`() {
        var response = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(),
        )

        assertThat(response.reviewers).hasSize(3)
        assertThat(response.reviewers).allMatch { it.isSelected == false }

        retailerNonBuyerUser.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = CreateBrandCartReviewRequestEventRequest(
                eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
                tokensOfAccountUsersRequestedForReview = listOf(
                    ownerAccountUserToken.id,
                    buyerAccountUserToken.id,
                ),
            ),
        )

        response = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(),
        )

        assertThat(response.reviewers).hasSize(3)
        assertThat(response.getPotentialReviewer(ownerAccountUserToken).isSelected).isTrue()
        assertThat(response.getPotentialReviewer(adminAccountUserToken).isSelected).isFalse()
        assertThat(response.getPotentialReviewer(buyerAccountUserToken).isSelected).isTrue()
    }

    @Test
    fun `get potential reviewers does not include requester if they have buyer permissions`() {
        val response = retailerOwnerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(),
        )

        with(response) {
            assertThat(reviewers).hasSize(2)
            assertThat(reviewers.map { it.accountUserToken })
                .doesNotContain(ownerAccountUserToken.id)
        }
    }

    @Test
    fun `can create brand cart review request for saved for later cart`() {
        // Mark the brand cart as saved for later
        retailerNonBuyerUser.updateBrandCartSavedForLater(brand.token, savedForLater = true)

        val request = CreateBrandCartReviewRequestEventRequest(
            eventType = CreateBrandCartReviewRequestEventRequest.EventType.REQUEST_REVIEW,
            tokensOfAccountUsersRequestedForReview = listOf(
                ownerAccountUserToken.id,
                adminAccountUserToken.id,
            ),
        )

        retailerNonBuyerUser.createBrandCartReviewRequest(
            brandToken = brand.token.id,
            request = request,
        )

        // Verify the reviewers are now marked as selected
        val responseAfterRequest = retailerNonBuyerUser.getPotentialBrandCartReviewers(
            request = GetPotentialBrandCartReviewersRequest(),
        )

        assertThat(responseAfterRequest.getPotentialReviewer(ownerAccountUserToken).isSelected).isTrue()
        assertThat(responseAfterRequest.getPotentialReviewer(adminAccountUserToken).isSelected).isTrue()
        assertThat(responseAfterRequest.getPotentialReviewer(buyerAccountUserToken).isSelected).isFalse()
    }

    private fun getAccountUserToken(retailerUserTester: RetailerUserTester): Token<ACCOUNT_USER> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
                addEq(accountUsers.userToken, retailerUserTester.userToken)
                addEq(accountUsers.retailerToken, retailerUserTester.retailerToken)
                project(accountUsers.token)
            }.uniqueResult()!!
        }
    }
}

private fun GetPotentialBrandCartReviewersResponse.getPotentialReviewer(
    accountUserToken: Token<ACCOUNT_USER>,
): GetPotentialBrandCartReviewersResponse.PotentialReviewer {
    return reviewers.single { it.accountUserToken == accountUserToken.id }
}
