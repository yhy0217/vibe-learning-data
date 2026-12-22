package com.faire.catalogs.admin_restock.events

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.admin_restock.jobs.AdminRestockNotificationJob
import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.persistence.restock.entities.DbAdminRestockNotification
import com.faire.catalogs.settings.AdminRestockNotificationSettings.ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductVariation
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object AdminRestockNotificationEventListenerComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class AdminRestockNotificationEventListenerComponentTest {
    @MiskTestModule
    private val module = AdminRestockNotificationEventListenerComponentTestModule

    @Inject
    private lateinit var listener: AdminRestockNotificationEventListener

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var notificationFactory: DbAdminRestockNotification.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private val adminUserToken = Token.generate<USER>()
    private val otherAdminUserToken = Token.generate<USER>()

    @Test
    fun `publishes one job per admin and option for an option-level event`() {
        val event = optionEvent(Token.generate<PRODUCT_OPTION>())
        subscribe(adminUserToken, event.productOptionToken!!)
        subscribe(adminUserToken, event.productOptionToken!!)
        subscribe(otherAdminUserToken, event.productOptionToken!!)
        subscribe(adminUserToken, Token.generate<PRODUCT_OPTION>())

        listener.consumeBatch(listOf(event))

        assertThat(jobPublisher.takePublishedJobs<AdminRestockNotificationJob>()).containsExactlyInAnyOrder(
            AdminRestockNotificationJob(adminUserToken = adminUserToken, productOptionToken = event.productOptionToken!!),
            AdminRestockNotificationJob(adminUserToken = otherAdminUserToken, productOptionToken = event.productOptionToken!!),
        )
    }

    @Test
    fun `a product-level event resolves to all of the product's options`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Color", "Red")))
            .addProductOption(listOf(ProductVariation("Color", "Blue")))
            .build(brand)
        val optionTokens = product.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        for (optionToken in optionTokens) {
            subscribe(adminUserToken, optionToken)
        }

        listener.consumeBatch(
            listOf(
                BackInStockNotificationEvent(
                    productToken = product.token!!.toToken(),
                    productOptionToken = null,
                    brandToken = brand.token,
                ),
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<AdminRestockNotificationJob>()).containsExactlyInAnyOrderElementsOf(
            optionTokens.map { AdminRestockNotificationJob(adminUserToken = adminUserToken, productOptionToken = it) },
        )
    }

    @Test
    fun `publishes nothing when there are no subscriptions`() {
        listener.consumeBatch(listOf(optionEvent(Token.generate<PRODUCT_OPTION>())))

        assertThat(jobPublisher.takePublishedJobs<AdminRestockNotificationJob>()).isEmpty()
    }

    @Test
    fun `publishes nothing when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202, false)
        val event = optionEvent(Token.generate<PRODUCT_OPTION>())
        subscribe(adminUserToken, event.productOptionToken!!)

        listener.consumeBatch(listOf(event))

        assertThat(jobPublisher.takePublishedJobs<AdminRestockNotificationJob>()).isEmpty()
    }

    private fun optionEvent(optionToken: Token<PRODUCT_OPTION>): BackInStockNotificationEvent {
        return BackInStockNotificationEvent(
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = optionToken,
            brandToken = Token.generate<BRAND>(),
        )
    }

    private fun subscribe(adminUserToken: Token<USER>, optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            notificationFactory.create(
                session = session,
                adminUserToken = adminUserToken,
                slackUserId = "U123",
                retailerToken = Token.generate<RETAILER>(),
                productOptionToken = optionToken,
            )
        }
    }
}
