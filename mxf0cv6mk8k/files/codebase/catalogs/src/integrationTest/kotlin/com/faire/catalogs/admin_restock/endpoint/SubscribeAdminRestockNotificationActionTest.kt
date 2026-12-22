package com.faire.catalogs.admin_restock.endpoint

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.restock.queries.AdminRestockNotificationQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.catalogs.admin_restock.SubscribeAdminRestockNotificationRequest
import com.faire.proto.catalogs.admin_restock.SubscribeAdminRestockNotificationResponse
import com.faire.retailers.internal_service.GetUserInformationByTokenResponse
import com.faire.slack.FakeSlackClient
import com.faire.slack.SlackUser
import com.faire.slack.SlackUserProfile
import com.faire.users.FakeInternalUserInformationServiceApi
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ADMIN_EMAIL = "admin@faire.com"
private const val SLACK_USER_ID = "U123"
private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [DEFAULT_EMPLOYEE]"
private const val EXACTLY_ONE_TOKEN_MESSAGE = "Provide exactly one of a product token or a product option token"

private data class ActiveSubscription(
    val adminUserToken: Token<USER>,
    val retailerToken: Token<RETAILER>,
    val slackUserId: String,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class SubscribeAdminRestockNotificationActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var internalUserInformationServiceApi: FakeInternalUserInformationServiceApi

    @Inject
    private lateinit var slackClient: FakeSlackClient

    @Inject
    private lateinit var transactor: Transactor

    private val waitingRetailerToken = Token.generate<RETAILER>()
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        val product = productBuilderProvider.get().build(brandBuilderProvider.get().build())
        productToken = product.token!!.toToken()
        productOptionToken = product.options.single().token!!.toToken()
        slackClient.mockUser(
            email = ADMIN_EMAIL,
            slackUser = SlackUser(
                id = SLACK_USER_ID,
                profile = SlackUserProfile(statusEmoji = "", statusText = "", realName = "Admin"),
            ),
        )
    }

    @Test
    fun `subscribes the signed-in admin to the product option restock`() {
        val admin = createAdminWithEmail()

        val response = admin.subscribe(productOptionToken = productOptionToken)

        assertThat(response.productOptionToken).isEqualTo(productOptionToken.id)
        assertThat(activeSubscriptions()).containsExactly(
            ActiveSubscription(
                adminUserToken = admin.userToken,
                retailerToken = waitingRetailerToken,
                slackUserId = SLACK_USER_ID,
            ),
        )
    }

    @Test
    fun `refuses an admin without the default employee capability and saves nothing`() {
        val admin = adminUserTesterFactory.create()

        assertThatThrownBy { admin.subscribe(productOptionToken = productOptionToken) }
            .isForbidden(MISSING_CAPABILITY_MESSAGE)

        assertThat(activeSubscriptions()).isEmpty()
    }

    @Test
    fun `subscribes the signed-in admin to the only option of a product`() {
        val admin = createAdminWithEmail()

        val response = admin.subscribe(productToken = productToken)

        assertThat(response.productOptionToken).isEqualTo(productOptionToken.id)
        assertThat(activeSubscriptions().map { it.adminUserToken }).containsExactly(admin.userToken)
    }

    @Test
    fun `refuses a request with both a product token and a product option token and saves nothing`() {
        val admin = createAdminWithEmail()

        assertThatThrownBy { admin.subscribe(productToken = productToken, productOptionToken = productOptionToken) }
            .isBadRequest(EXACTLY_ONE_TOKEN_MESSAGE)

        assertThat(activeSubscriptions()).isEmpty()
    }

    private fun createAdminWithEmail(): AdminUserTester {
        val admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.DEFAULT_EMPLOYEE))
        internalUserInformationServiceApi.setUserInformationByToken(
            userToken = admin.userToken.id,
            userInformation = GetUserInformationByTokenResponse(emailAddress = ADMIN_EMAIL),
        )
        return admin
    }

    private fun AdminUserTester.subscribe(
        productToken: Token<PRODUCT>? = null,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
    ): SubscribeAdminRestockNotificationResponse {
        return action<SubscribeAdminRestockNotificationAction>().subscribe(
            SubscribeAdminRestockNotificationRequest(
                retailerToken = waitingRetailerToken.id,
                productOptionToken = productOptionToken?.id,
                productToken = productToken?.id,
            ),
        )
    }

    private fun activeSubscriptions(): List<ActiveSubscription> {
        return transactor.callPrimaryReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(productOptionToken))
                .map { subscription ->
                    ActiveSubscription(
                        adminUserToken = subscription.adminUserToken,
                        retailerToken = subscription.retailerToken,
                        slackUserId = subscription.slackUserId,
                    )
                }
        }
    }
}
