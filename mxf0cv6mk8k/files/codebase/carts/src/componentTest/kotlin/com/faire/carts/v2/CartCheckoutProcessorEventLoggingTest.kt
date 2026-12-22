package com.faire.carts.v2

import com.faire.FakeInalyticsServiceClientModule
import com.faire.TestInalyticsServiceClient
import com.faire.carts.AddCollaboratorToBrandCartsEvent
import com.faire.carts.CartItemDbSeeder
import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.CartsSchemaValidatorSuppressionsModule
import com.faire.carts.RecalculateBrandCartReviewAlertBannersEvent
import com.faire.carts.SqlDelightModule
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbCart
import com.faire.carts.replication.RetailerEventConsumer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.jwt.TestSessionsJwtModule
import com.faire.core.time.TestClock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCapabilitiesPersistenceModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.user_event_types.CartItemCheckoutEvent
import com.faire.retailers.createRetailer
import com.faire.retailers.insider.CartAvailableMembershipDataLoader
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.sessions.FakeSessionsClientModule
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

private const val CART_ITEM_CHECKOUT_EVENT_KEY = "cart-cart_item_checkout_event-action_category_unknown"

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartCheckoutProcessorEventLoggingTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                BaseFaireMiskTestModule(
                    serviceName = CARTS_APP_NAME,
                    webConfig = WebConfig(port = 0),
                    installSettings = true,
                ),
            )
            install(TestCockroachDbModule(CARTS_APP_NAME))
            install(CartsSchemaValidatorSuppressionsModule)
            install(CoreProductsPersistenceModule)
            install(InventoryQuantityAdaptersModule)
            install(LocalizableStringReadModule)
            install(TestWireAdapterModule)
            install(
                object : AbstractEntitiesModule() {
                    override val entities: Set<KClass<out DbEntity>> = CartsEntitiesModule.entities

                    @Provides
                    @Singleton
                    fun providesDisplayableEntityFinders():
                        MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
                        return mutableSetOf()
                    }
                },
            )
            install(SqlDelightModule())
            install(FakeInalyticsServiceClientModule)
            install(BatchEventConsumerModule.create<RetailerEventConsumer>())
            install(EventPublisherModule.create<AddCollaboratorToBrandCartsEvent>())
            install(EventPublisherModule.create<RecalculateBrandCartReviewAlertBannersEvent>())
            bind<BrandInvoiceCartChecker>().to<CartsBrandInvoiceCartChecker>()
            bind<CoreInsiderEligibilityService.DataLoader>().to<CartAvailableMembershipDataLoader>()
            install(FakeSessionsClientModule())
            install(TestSessionsJwtModule())
            install(TestCapabilitiesPersistenceModule)
        }
    }

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dbBrandCartFactory: DbBrandCart.Factory

    @Inject
    private lateinit var cartItemDbSeeder: CartItemDbSeeder

    @Inject
    private lateinit var inalyticsServiceClient: TestInalyticsServiceClient

    @Inject
    private lateinit var cartCheckoutProcessor: CartCheckoutProcessor

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var cartToken: Token<CART>

    @BeforeEach
    fun setup() {
        migratorService.startService()

        retailerToken = Token.generate()
        cartToken = Token.generate()
        transactor.callPrimary { session ->
            DbCart.create(
                session = session,
                retailerToken = retailerToken,
                now = clock.currentDateTime(),
                cartToken = cartToken,
            )
        }
        serviceEventFixture.createRetailer(eventIdentifier = retailerToken, cartToken = cartToken)
    }

    @Test
    fun `regular checkout logs one event per positive quantity item`() {
        val brandToken = Token.generate<BRAND>()
        val seededItems = seedBrandCartItems(brandToken = brandToken, quantities = listOf(2L, 5L, 0L))
        val firstItem = seededItems[0]
        val secondItem = seededItems[1]
        val checkedOutAt = clock.currentTimeMillis()

        checkout(brandTokens = setOf(brandToken), isForBrandInvoice = false)

        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).allSatisfy { event ->
            assertThat(event.eventKey).isEqualTo(CART_ITEM_CHECKOUT_EVENT_KEY)
        }
        assertThat(capturedEvents.map { it.eventModel?.cartItemCheckoutEvent }).containsExactlyInAnyOrderElementsOf(
            listOf(firstItem, secondItem).map { seededItem ->
                CartItemCheckoutEvent(
                    retailerToken = retailerToken.id,
                    productToken = seededItem.productToken.id,
                    cartItemToken = seededItem.cartItemToken.id,
                    checkedOutAt = checkedOutAt,
                )
            },
        )
    }

    @Test
    fun `brand invoice checkout logs each positive quantity item once across retries`() {
        val brandToken = Token.generate<BRAND>()
        val positiveQuantityItem = seedBrandCartItems(brandToken = brandToken, quantities = listOf(4L, 0L))[0]

        checkout(brandTokens = setOf(brandToken), isForBrandInvoice = true)
        checkout(brandTokens = setOf(brandToken), isForBrandInvoice = true)

        assertThat(
            inalyticsServiceClient.getAllCapturedEventRequests().map { it.eventModel?.cartItemCheckoutEvent?.cartItemToken },
        ).containsExactly(positiveQuantityItem.cartItemToken.id)
    }

    private fun checkout(brandTokens: Set<Token<BRAND>>, isForBrandInvoice: Boolean) {
        cartCheckoutProcessor.checkout(
            retailerCartToken = cartToken,
            orderCartToken = null,
            brandTokens = brandTokens,
            isForBrandInvoice = isForBrandInvoice,
            includeOnlySelectedItems = false,
            cartItemTokens = setOf(),
        )
    }

    private fun seedBrandCartItems(brandToken: Token<BRAND>, quantities: List<Long>): List<SeededCartItem> {
        val brandCartToken = transactor.callPrimary { session ->
            dbBrandCartFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = CartQueries.findByToken(session, cartToken),
                brandToken = brandToken,
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            ).token
        }
        return quantities.map { quantity ->
            val productToken = Token.generate<PRODUCT>()
            val cartItemToken = cartItemDbSeeder.seed(
                cartToken = cartToken,
                productToken = productToken,
                quantity = quantity,
                brandToken = brandToken,
                brandCartToken = brandCartToken,
            )
            SeededCartItem(cartItemToken = cartItemToken, productToken = productToken)
        }
    }

    private data class SeededCartItem(
        val cartItemToken: Token<CART_ITEM>,
        val productToken: Token<PRODUCT>,
    )
}
