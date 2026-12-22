package com.faire.catalogs.admin_restock.jobs

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.restock.entities.DbAdminRestockNotification
import com.faire.catalogs.persistence.restock.queries.AdminRestockNotificationQueries
import com.faire.catalogs.settings.AdminRestockNotificationSettings.ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.settings.SettingsMutator
import com.faire.slack.FakeSlackClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SLACK_USER_ID = "U123"

private object AdminRestockNotificationJobHandlerComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class AdminRestockNotificationJobHandlerComponentTest {
    @MiskTestModule
    private val module = AdminRestockNotificationJobHandlerComponentTestModule

    @Inject
    private lateinit var handler: AdminRestockNotificationJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var notificationFactory: DbAdminRestockNotification.Factory

    @Inject
    private lateinit var slackClient: FakeSlackClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private val adminUserToken = Token.generate<USER>()
    private val firstRetailer = Token.generate<RETAILER>()
    private val secondRetailer = Token.generate<RETAILER>()

    @Test
    fun `sends one DM listing every waiting retailer and completes the subscriptions`() {
        val optionToken = createOption(availableUnits = 5)
        subscribe(firstRetailer, optionToken)
        subscribe(secondRetailer, optionToken)

        handler.handle(AdminRestockNotificationJob(adminUserToken = adminUserToken, productOptionToken = optionToken))

        val sent = slackClient.postMessageActions.single()
        assertThat(sent.channel).isEqualTo(SLACK_USER_ID)
        assertThat(sent.productionOnly).isFalse()
        assertThat(sent.message)
            .contains("Acme - Candle (Large)")
            .contains("5 units back in stock.")
            .contains("|$firstRetailer>")
            .contains("|$secondRetailer>")
        assertThat(activeSubscriptionCount(optionToken)).isEqualTo(0)
    }

    @Test
    fun `a retried job does not send the DM again`() {
        val optionToken = createOption(availableUnits = 5)
        subscribe(firstRetailer, optionToken)
        val job = AdminRestockNotificationJob(adminUserToken = adminUserToken, productOptionToken = optionToken)

        handler.handle(job)
        handler.handle(job)

        assertThat(slackClient.postMessageActions).hasSize(1)
    }

    @Test
    fun `keeps the subscription active when the option is out of stock again`() {
        val optionToken = createOption(availableUnits = 0)
        subscribe(firstRetailer, optionToken)

        handler.handle(AdminRestockNotificationJob(adminUserToken = adminUserToken, productOptionToken = optionToken))

        assertThat(slackClient.postMessageActions).isEmpty()
        assertThat(activeSubscriptionCount(optionToken)).isEqualTo(1)
    }

    @Test
    fun `sends nothing when the option no longer exists`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        subscribe(firstRetailer, optionToken)

        handler.handle(AdminRestockNotificationJob(adminUserToken = adminUserToken, productOptionToken = optionToken))

        assertThat(slackClient.postMessageActions).isEmpty()
    }

    @Test
    fun `does nothing when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202, false)
        val optionToken = createOption(availableUnits = 5)
        subscribe(firstRetailer, optionToken)

        handler.handle(AdminRestockNotificationJob(adminUserToken = adminUserToken, productOptionToken = optionToken))

        assertThat(slackClient.postMessageActions).isEmpty()
        assertThat(activeSubscriptionCount(optionToken)).isEqualTo(1)
    }

    private fun createOption(availableUnits: Long): Token<PRODUCT_OPTION> {
        val brand = brandBuilderProvider.get().setName("Acme").build()
        val product = productBuilderProvider.get()
            .setName("Candle")
            .addProductOptionVariant("Size", "Large") { availableUnits(availableUnits) }
            .build(brand)
        return product.options.single().token!!.toToken()
    }

    private fun subscribe(retailerToken: Token<RETAILER>, optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            notificationFactory.create(
                session = session,
                adminUserToken = adminUserToken,
                slackUserId = SLACK_USER_ID,
                retailerToken = retailerToken,
                productOptionToken = optionToken,
            )
        }
    }

    private fun activeSubscriptionCount(optionToken: Token<PRODUCT_OPTION>): Int {
        return transactor.callPrimaryReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(optionToken)).size
        }
    }
}
