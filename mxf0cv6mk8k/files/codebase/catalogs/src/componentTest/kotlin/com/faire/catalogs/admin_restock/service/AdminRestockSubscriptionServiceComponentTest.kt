package com.faire.catalogs.admin_restock.service

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.restock.queries.AdminRestockNotificationQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState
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

private object AdminRestockSubscriptionServiceComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class AdminRestockSubscriptionServiceComponentTest {
    @MiskTestModule
    private val module = AdminRestockSubscriptionServiceComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalUserInformationServiceApi: FakeInternalUserInformationServiceApi

    @Inject
    private lateinit var slackClient: FakeSlackClient

    @Inject
    private lateinit var service: AdminRestockSubscriptionService

    private val adminUserToken = Token.generate<USER>()
    private val retailerToken = Token.generate<RETAILER>()

    @BeforeEach
    fun setUp() {
        internalUserInformationServiceApi.setUserInformationByToken(
            userToken = adminUserToken.id,
            userInformation = GetUserInformationByTokenResponse(emailAddress = ADMIN_EMAIL),
        )
        slackClient.mockUser(
            email = ADMIN_EMAIL,
            slackUser = SlackUser(
                id = SLACK_USER_ID,
                profile = SlackUserProfile(statusEmoji = "", statusText = "", realName = "Admin"),
            ),
        )
    }

    @Test
    fun `subscribe saves an active subscription with the Slack user id of the admin`() {
        val optionToken = createProductOptionToken()

        service.subscribe(adminUserToken, retailerToken, optionToken)

        val subscription = transactor.callPrimaryReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(optionToken)).single()
        }
        assertThat(subscription.adminUserToken).isEqualTo(adminUserToken)
        assertThat(subscription.retailerToken).isEqualTo(retailerToken)
        assertThat(subscription.slackUserId).isEqualTo(SLACK_USER_ID)
    }

    @Test
    fun `subscribe twice for the same retailer and option keeps a single active subscription`() {
        val optionToken = createProductOptionToken()

        service.subscribe(adminUserToken, retailerToken, optionToken)
        service.subscribe(adminUserToken, retailerToken, optionToken)

        assertThat(countActive(optionToken)).isEqualTo(1)
    }

    @Test
    fun `subscribe fails and saves nothing when the product option does not exist`() {
        val unknownOptionToken = Token.generate<PRODUCT_OPTION>()

        assertThatThrownBy { service.subscribe(adminUserToken, retailerToken, unknownOptionToken) }
            .isNotFound("Product option $unknownOptionToken not found")

        assertThat(countActive(unknownOptionToken)).isEqualTo(0)
    }

    @Test
    fun `subscribe fails and saves nothing when the product option is deleted`() {
        val brand = brandBuilderProvider.get().build()
        val deletedProduct = productBuilderProvider.get().setLifecycleState(LifecycleState.SOFT_DELETED).build(brand)
        val deletedOptionToken = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findOptionTokensForProducts(session, listOf(deletedProduct.token!!.toToken()))
                .values.single().single()
        }

        assertThatThrownBy { service.subscribe(adminUserToken, retailerToken, deletedOptionToken) }
            .isNotFound("Product option $deletedOptionToken not found")

        assertThat(countActive(deletedOptionToken)).isEqualTo(0)
    }

    @Test
    fun `subscribe to product subscribes to its only option and returns the option token`() {
        val product = productBuilderProvider.get().build(brandBuilderProvider.get().build())
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val subscribedOptionToken = service.subscribeToOnlyOption(adminUserToken, retailerToken, productToken)

        assertThat(subscribedOptionToken).isEqualTo(optionToken)
        assertThat(countActive(optionToken)).isEqualTo(1)
    }

    @Test
    fun `subscribe to product ignores soft-deleted options when counting options`() {
        val (productToken, optionTokens) = createProductWithOptions("Red", "Blue")
        val liveOptionToken = optionTokens[0]
        val deletedOptionToken = optionTokens[1]
        softDeleteOption(deletedOptionToken)

        val subscribedOptionToken = service.subscribeToOnlyOption(adminUserToken, retailerToken, productToken)

        assertThat(subscribedOptionToken).isEqualTo(liveOptionToken)
        assertThat(countActive(liveOptionToken)).isEqualTo(1)
        assertThat(countActive(deletedOptionToken)).isEqualTo(0)
    }

    @Test
    fun `subscribe to product fails, lists the option tokens and saves nothing when it has several options`() {
        val (productToken, optionTokens) = createProductWithOptions("Red", "Blue")

        assertThatThrownBy { service.subscribeToOnlyOption(adminUserToken, retailerToken, productToken) }
            .isBadRequest()
            .hasMessageStartingWith("Product $productToken has 2 options. Enter one of these product option tokens")
            .hasMessageContainingAll(*optionTokens.map { it.id }.toTypedArray())

        assertThat(optionTokens.map { countActive(it) }).containsOnly(0)
    }

    @Test
    fun `subscribe to product fails when all of its options are soft-deleted`() {
        val product = productBuilderProvider.get().build(brandBuilderProvider.get().build())
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        softDeleteOption(optionToken)

        assertThatThrownBy { service.subscribeToOnlyOption(adminUserToken, retailerToken, productToken) }
            .isBadRequest("Product $productToken has no options to subscribe to", entityToken = productToken)

        assertThat(countActive(optionToken)).isEqualTo(0)
    }

    @Test
    fun `subscribe to product fails and saves nothing when the product is soft-deleted but its option is not`() {
        val product = productBuilderProvider.get().build(brandBuilderProvider.get().build())
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.states.delete()
            session.update(dbProduct)
        }

        assertThatThrownBy { service.subscribeToOnlyOption(adminUserToken, retailerToken, productToken) }
            .isNotFound("Product $productToken not found")

        assertThat(countActive(optionToken)).isEqualTo(0)
    }

    @Test
    fun `subscribe to product fails when the product does not exist`() {
        val unknownProductToken = Token.generate<PRODUCT>()

        assertThatThrownBy { service.subscribeToOnlyOption(adminUserToken, retailerToken, unknownProductToken) }
            .isNotFound("Product $unknownProductToken not found")
    }

    private fun createProductWithOptions(vararg colors: String): Pair<Token<PRODUCT>, List<Token<PRODUCT_OPTION>>> {
        val product = productBuilderProvider.get()
            .addVariations("Color", *colors)
            .build(brandBuilderProvider.get().build())
        return product.token!!.toToken<PRODUCT>() to product.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
    }

    private fun softDeleteOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val option = ProductOptionQueries.findByToken(session, optionToken)
            option.states.delete()
            session.update(option)
        }
    }

    private fun createProductOptionToken(): Token<PRODUCT_OPTION> {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        return product.options.single().token!!.toToken()
    }

    private fun countActive(optionToken: Token<PRODUCT_OPTION>): Int {
        return transactor.callPrimaryReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(optionToken)).size
        }
    }
}
