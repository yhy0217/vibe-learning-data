package com.faire.product

import com.faire.api.isNotFound
import com.faire.backend.braze.MonolithBrazeRecipientResolverModule
import com.faire.brand.BasicBrandViewQueries
import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration
import com.faire.comms_planner.braze.eventsender.BrazeEventSenderModule
import com.faire.comms_planner.braze.eventsender.SendBrazeEventRequest
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.events.DbEventSubscriptionTable
import com.faire.events.EventSubscriptionQueries
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.safety.DbBackendAdminDelistedProduct
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.product_delisting.DelistedProduct.Reason.PRICING_VIOLATION
import com.faire.retailers.DbRetailer
import com.faire.retailers.DbRetailerStore
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.BasicUserQueries
import com.faire.users.DbAccountUser
import com.faire.users.DbUser
import com.faire.users.RetailerDbSeeder
import com.faire.users.UserDbSeeder
import com.faire.users.retailerToken
import com.faire.vendor.braze.BrazeEventName.BACK_IN_STOCK_SUBSCRIBED
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.BrazeFakeModule
import com.faire.vendor.braze.client_data.BrazeBackInStockSubscribedData
import com.faire.yawn.project.YawnProjections
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INVENTORY)
internal class BackendBackInStockSubscriberTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbAccountUser::class,
            DbBackendAdminDelistedProduct::class,
            DbBrand::class,
            DbRetailer::class,
            DbRetailerStore::class,
            DbUser::class,
        )
        .addModules(
            BackendDbInfraTestModule,
            BrazeFakeModule,
            BrazeEventSenderModule(),
            RealEventPublisherModule(),
            MonolithBrazeRecipientResolverModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<BackInStockSubscribedNotifier>().to<FakeBackInStockSubscribedNotifier>()
                    install(
                        BrazeEventConfiguration
                            .builder<BackInStockSubscribedBrazeEventParameters>()
                            .eventName(BACK_IN_STOCK_SUBSCRIBED)
                            .senderClass<BackInStockSubscribedBrazeEventSender>()
                            .buildModule(),
                    )
                }
            },
        )
        .withClassUnderTest(
            BackendBackInStockSubscriber::class,
            BackInStockSubscribedBrazeEventSender::class,
        )
        .build()

    @Inject
    private lateinit var subscriber: BackendBackInStockSubscriber

    @Inject
    private lateinit var backInStockSubscribedNotifier: FakeBackInStockSubscribedNotifier

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var delistedProductFactory: DbBackendAdminDelistedProduct.Factory

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var userDbSeeder: UserDbSeeder

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var gson: Gson

    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>

    @Before
    fun setup() {
        brandToken = brandDbSeeder.seed()
        retailerToken = retailerDbSeeder.seed().retailerToken()
        jobPublisher.runJobs(shouldRunJobs = true)
    }

    @Test
    fun `watchProduct throws not found when the product does not exist`() {
        val userToken = userDbSeeder.seed()
        val missingProductToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            subscriber.watchProduct(retailerToken, userToken, missingProductToken)
        }.isNotFound("Product $missingProductToken does not exist")
    }

    @Test
    fun `watchProductOption throws not found when the product option does not exist`() {
        val userToken = userDbSeeder.seed()
        val missingOptionToken = Token.generate<PRODUCT_OPTION>()

        assertThatThrownBy {
            subscriber.watchProductOption(retailerToken, userToken, missingOptionToken)
        }.isNotFound("Product option $missingOptionToken does not exist")
    }

    @Test
    fun `watchProduct does not create a subscription for a draft product`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken(lifecycleState = DRAFT)

        assertThatThrownBy {
            subscriber.watchProduct(retailerToken, userToken, productToken)
        }.isNotFound("Product $productToken does not exist")

        assertNoWatchWasCreated()
    }

    @Test
    fun `watchProductOption requires a published parent product`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken(lifecycleState = UNPUBLISHED)
        val optionToken = createProductOptionToken(productToken = productToken)

        assertThatThrownBy {
            subscriber.watchProductOption(retailerToken, userToken, optionToken)
        }.isNotFound("Product option $optionToken does not exist")

        assertNoWatchWasCreated()
    }

    @Test
    fun `watchProductOption does not create a subscription for a deleted option`() {
        val userToken = userDbSeeder.seed()
        val optionToken = createProductOptionToken(lifecycleState = SOFT_DELETED)

        assertThatThrownBy {
            subscriber.watchProductOption(retailerToken, userToken, optionToken)
        }.isNotFound("Product option $optionToken does not exist")

        assertNoWatchWasCreated()
    }

    @Test
    fun `watchProduct does not create a subscription for a delisted published product`() {
        val userToken = userDbSeeder.seed()
        val delistingUserToken = userDbSeeder.seed()
        val productToken = transactor.callPrimary { session ->
            val product = ProductComponentTestFixture.create(session = session, brandToken = brandToken)
            delistedProductFactory.create(
                session = session,
                product = product,
                brand = BasicBrandViewQueries.findByToken(session, brandToken),
                delistReason = PRICING_VIOLATION,
                delistComment = null,
                delistedByUser = BasicUserQueries.findByToken(session, delistingUserToken),
            )
            product.token
        }

        assertThatThrownBy {
            subscriber.watchProduct(retailerToken, userToken, productToken)
        }.isNotFound("Product $productToken does not exist")

        assertNoWatchWasCreated()
    }

    @Test
    fun `watchProduct creates a subscription for a published product with sales paused`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken(state = SALES_PAUSED)

        subscriber.watchProduct(retailerToken, userToken, productToken)

        assertThat(countBackInStockSubscriptions()).isEqualTo(1)
        val event = subscribedEvents().single()
        assertThat(event.userToken).isEqualTo(userToken)
        with(event.subscribedData()) {
            assertThat(this.productToken).isEqualTo(productToken.id)
            assertThat(productOptionToken).isNull()
        }
    }

    @Test
    fun `watching a product option fires a subscribed event for that option`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken(state = SALES_PAUSED)
        val optionToken = createProductOptionToken(productToken = productToken, state = SALES_PAUSED)

        subscriber.watchProductOption(retailerToken, userToken, optionToken)

        val event = subscribedEvents().single()
        assertThat(event.userToken).isEqualTo(userToken)
        with(event.subscribedData()) {
            assertThat(this.productToken).isEqualTo(productToken.id)
            assertThat(productOptionToken).isEqualTo(optionToken.id)
        }
    }

    @Test
    fun `watchProduct still creates a subscription when subscribed notify fails`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken()
        backInStockSubscribedNotifier.notifyFailure = RuntimeException("braze unavailable")

        subscriber.watchProduct(retailerToken, userToken, productToken)

        assertThat(countBackInStockSubscriptions()).isEqualTo(1)
        assertThat(subscribedEvents()).isEmpty()
    }

    @Test
    fun `watching a product repeatedly does not create a duplicate subscription`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken()

        subscriber.watchProduct(retailerToken, userToken, productToken)
        subscriber.watchProduct(retailerToken, userToken, productToken)
        subscriber.watchProduct(retailerToken, userToken, productToken)

        assertThat(countBackInStockSubscriptions()).isEqualTo(1)
        assertThat(subscribedEvents()).hasSize(1)
    }

    @Test
    fun `rewatching a product option after unwatching flips the deleted flag instead of creating a new row`() {
        val userToken = userDbSeeder.seed()
        val optionToken = createProductOptionToken()

        subscriber.watchProductOption(retailerToken, userToken, optionToken)
        assertThat(countBackInStockSubscriptions()).isEqualTo(1)

        subscriber.unwatchProductOption(retailerToken, userToken, optionToken)
        assertThat(countBackInStockSubscriptions()).isEqualTo(1)
        assertThat(subscribedOptionTokens(userToken, optionToken)).isEmpty()

        subscriber.watchProductOption(retailerToken, userToken, optionToken)

        assertThat(countBackInStockSubscriptions()).isEqualTo(1)
        assertThat(subscribedOptionTokens(userToken, optionToken)).containsExactly(optionToken.id)
        assertThat(subscribedEvents()).hasSize(2)
    }

    @Test
    fun `a watch can be removed but not reactivated after the product is unpublished`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken()
        val optionToken = createProductOptionToken(productToken = productToken)
        subscriber.watchProductOption(retailerToken, userToken, optionToken)
        transactor.callPrimary { session ->
            ProductComponentTestFixture.update(session, productToken, lifecycleState = UNPUBLISHED)
        }

        subscriber.unwatchProductOption(retailerToken, userToken, optionToken)
        assertThatThrownBy {
            subscriber.watchProductOption(retailerToken, userToken, optionToken)
        }.isNotFound("Product option $optionToken does not exist")

        assertThat(countBackInStockSubscriptions()).isEqualTo(1)
        assertThat(subscribedOptionTokens(userToken, optionToken)).isEmpty()
        assertThat(subscribedEvents()).hasSize(1)
    }

    @Test
    fun `unwatching a product option also deletes the notification for its product`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken()
        val inactiveOptionToken = createProductOptionToken(productToken = productToken, name = "Backordered Option")

        subscriber.watchProduct(retailerToken, userToken, productToken)
        subscriber.watchProductOption(retailerToken, userToken, inactiveOptionToken)
        assertThat(countBackInStockSubscriptions()).isEqualTo(2)
        assertThat(incompleteSubscriptions(userToken, productToken.id, inactiveOptionToken.id))
            .containsExactlyInAnyOrder(productToken.id, inactiveOptionToken.id)

        subscriber.unwatchProductOption(retailerToken, userToken, inactiveOptionToken)

        assertThat(incompleteSubscriptions(userToken, productToken.id, inactiveOptionToken.id)).isEmpty()
    }

    @Test
    fun `unwatching a product option does not fire a subscribed event for the option or its product`() {
        val userToken = userDbSeeder.seed()
        val productToken = createProductToken()
        val optionToken = createProductOptionToken(productToken = productToken)

        subscriber.watchProduct(retailerToken, userToken, productToken)
        subscriber.watchProductOption(retailerToken, userToken, optionToken)
        assertThat(subscribedEvents()).hasSize(2)

        subscriber.unwatchProductOption(retailerToken, userToken, optionToken)

        assertThat(subscribedEvents()).hasSize(2)
        assertThat(subscribedEvents().map { it.subscribedData().productOptionToken })
            .containsExactly(null, optionToken.id)
    }

    @Test
    fun `getProductOptionsWithExistingSubscription returns only the subscribed and existing option tokens`() {
        val userToken = userDbSeeder.seed()
        val subscribedOptionToken = createProductOptionToken()
        val unsubscribedOptionToken = createProductOptionToken()

        subscriber.watchProductOption(retailerToken, userToken, subscribedOptionToken)

        val result = subscriber.getProductOptionsWithExistingSubscription(
            retailerToken = retailerToken,
            userToken = userToken,
            productOptionTokens = setOf(
                subscribedOptionToken,
                unsubscribedOptionToken,
                Token.generate<PRODUCT_OPTION>(),
            ),
        )

        assertThat(result).containsExactly(subscribedOptionToken.id)
    }

    private fun assertNoWatchWasCreated() {
        assertThat(countBackInStockSubscriptions()).isEqualTo(0L)
        assertThat(subscribedEvents()).isEmpty()
    }

    private fun subscribedEvents(): List<SendBrazeEventRequest> {
        return eventBus.listPublishedEvents<SendBrazeEventRequest>()
            .filter { it.eventName == BACK_IN_STOCK_SUBSCRIBED }
    }

    private fun SendBrazeEventRequest.subscribedData(): BrazeBackInStockSubscribedData {
        return gson.fromJson(propertiesJson, BrazeEventProperties::class.java).brazeBackInStockSubscribedData!!
    }

    private fun subscribedOptionTokens(userToken: Token<USER>, optionToken: Token<PRODUCT_OPTION>): Set<String> {
        return subscriber.getProductOptionsWithExistingSubscription(
            retailerToken = retailerToken,
            userToken = userToken,
            productOptionTokens = setOf(optionToken),
        )
    }

    private fun incompleteSubscriptions(userToken: Token<USER>, vararg eventIdentifiers: String): Set<String> {
        return transactor.callPrimary { session ->
            EventSubscriptionQueries.getIncompleteSubscriptions(
                session = session,
                eventType = EventSubscriptionType.BACK_IN_STOCK,
                recipientIdentifiers = listOf(userToken.id),
                eventIdentifiers = eventIdentifiers.toList(),
            )
        }
    }

    private fun createProductToken(
        lifecycleState: LifecycleState = PUBLISHED,
        state: State = FOR_SALE,
    ): Token<PRODUCT> {
        return transactor.callPrimary { session ->
            ProductComponentTestFixture.create(
                session = session,
                brandToken = brandToken,
                lifecycleState = lifecycleState,
                state = state,
            ).token
        }
    }

    private fun createProductOptionToken(
        productToken: Token<PRODUCT> = createProductToken(),
        name: String = "Default Option",
        lifecycleState: LifecycleState = PUBLISHED,
        state: State = FOR_SALE,
    ): Token<PRODUCT_OPTION> {
        return transactor.callPrimary { session ->
            ProductOptionComponentTestFixture.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                name = name,
                lifecycleState = lifecycleState,
                state = state,
            ).token
        }
    }

    private fun countBackInStockSubscriptions(): Long = transactor.callReplicaReadOnly { session ->
        session.createYawnProjectedCriteria(DbEventSubscriptionTable) { eventSubscriptions ->
            addEq(eventSubscriptions.eventType, EventSubscriptionType.BACK_IN_STOCK)
            project(YawnProjections.countDistinct(eventSubscriptions.id))
        }.uniqueResult() ?: 0
    }
}
