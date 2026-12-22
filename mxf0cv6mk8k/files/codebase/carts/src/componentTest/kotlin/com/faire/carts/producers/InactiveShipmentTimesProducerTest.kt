package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.CartItemDbSeeder
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CartsAppConfig
import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.persistence.DbCartItemIssueResolution
import com.faire.carts.replication.UpdateHasAvailableProductJobHandler
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.carts.v2.CartProductLoader
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.google.inject.Provides
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class InactiveShipmentTimesProducerTest {
    private val cartProductLoaderStub = mockk<CartProductLoader>()
    private val preorderMinimumGroupingLoaderStub = mockk<PreorderMinimumGroupingLoader>()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CartsAppConfig>(CARTS_APP_NAME, TESTING)
            install(ConfigModule.create(CARTS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CARTS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CARTS_APP_NAME))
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
            install(CoreProductsPersistenceModule)
            install(InventoryQuantityAdaptersModule)
            install(LocalizableStringReadModule)
            install(TestWireAdapterModule)
            bind<UpdateHasAvailableProductJobHandler>().toInstance(mockk(relaxed = true))
            bind<CartsCartProductLoader>().toInstance(mockk(relaxed = true))
            bind<CartProductLoader>().toInstance(cartProductLoaderStub)
            bind<PreorderMinimumGroupingLoader>().toInstance(preorderMinimumGroupingLoaderStub)
        }
    }

    @Inject
    private lateinit var inactiveShipmentTimesProducer: InactiveShipmentTimesProducer

    @Inject
    private lateinit var cartItemDbSeeder: CartItemDbSeeder

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbCartItemIssueResolutionFactory: DbCartItemIssueResolution.Factory

    private val cartToken = Token.generate<CART>()
    private val brandTokenByPreorderOptionToken = mutableMapOf<Token<PRODUCT_OPTION>, Token<BRAND>>()
    private val perShipDateBrandTokens = mutableSetOf<Token<BRAND>>()
    private val groupingLoadRequests = mutableListOf<Collection<Token<BRAND>>>()

    @BeforeEach
    fun setup() {
        every { preorderMinimumGroupingLoaderStub.load(any(), any()) } answers {
            groupingLoadRequests.add(firstArg())
            firstArg<Collection<Token<BRAND>>>().associateWith { if (it in perShipDateBrandTokens) PER_SHIP_DATE else WITH_ATS_ORDERS }
        }
        every { cartProductLoaderStub.loadCartProductOptionsForRetrieval(any(), any()) } answers {
            firstArg<Collection<Token<PRODUCT_OPTION>>>()
                .filter { it in brandTokenByPreorderOptionToken }
                .associateWith { productOptionToken ->
                    CartProductOptionForCartRetrievalFixture.create(
                        token = productOptionToken,
                        brandToken = brandTokenByPreorderOptionToken.getValue(productOptionToken),
                        orderabilityType = PREORDER,
                        expectedShipDate = clock.currentDateTime().plusDays(30).millis,
                        expectedShipWindowDays = 14,
                    )
                }
        }
    }

    @Test
    fun `produces the latest saved-for-later and retailer-removed time per shipment for a separate-minimums brand`() {
        val brandToken = perShipDateBrandToken()
        val savedAt = clock.currentDateTime().minusHours(3)
        val savedItem = CartItemFixture.create(brandToken = brandToken).copy(savedForLater = true, lastModifiedByRetailerAt = savedAt.millis)
        val savedWithoutEditTime = CartItemFixture.create(brandToken = brandToken).copy(savedForLater = true)
        val editedAt = clock.currentDateTime().minusHours(1)
        seedRemoved(brandToken, lastModifiedByRetailerAt = editedAt)
        seedRemoved(brandToken, lastModifiedByRetailerAt = editedAt.minusHours(4))
        seedRemoved(brandToken, lastModifiedByRetailerAt = null)
        seedRemoved(brandToken, lastModifiedByRetailerAt = editedAt.plusMinutes(1), checkedOutAt = editedAt)
        seedRemoved(brandToken, lastModifiedByRetailerAt = editedAt.plusMinutes(1), quantity = 1L)
        seedRemoved(brandToken, lastModifiedByRetailerAt = editedAt.plusMinutes(1), cartToken = Token.generate())
        seedAcknowledgedAutoRemoval(seedRemoved(brandToken, lastModifiedByRetailerAt = editedAt.plusMinutes(1)))

        val result = produce(brandCartWithLivePreorder(brandToken, savedItem, savedWithoutEditTime))

        assertThat(result.lastModifiedAtByBrand).isEqualTo(
            mapOf(
                brandToken to mapOf(
                    BrandCartShipmentKey(isPreorder = false, shipDate = null) to savedAt.millis,
                    BrandCartShipmentKey(isPreorder = true, shipDate = clock.currentDateTime().plusDays(30).toLocalDate()) to
                        editedAt.millis,
                ),
            ),
        )
    }

    @Test
    fun `brands without a live preorder or without separate minimums get no inactive times`() {
        val inStockOnlyBrandToken = perShipDateBrandToken()
        val optedOutBrandToken = Token.generate<BRAND>()
        val editedAt = clock.currentTimeMillis()
        listOf(inStockOnlyBrandToken, optedOutBrandToken).forEach {
            seedRemoved(it, lastModifiedByRetailerAt = clock.currentDateTime())
        }

        val result = produce(
            BrandCartFixture.create(
                brandToken = inStockOnlyBrandToken,
                items = listOf(
                    CartItemFixture.create(brandToken = inStockOnlyBrandToken),
                    CartItemFixture.create(brandToken = inStockOnlyBrandToken, preordered = true)
                        .copy(savedForLater = true, lastModifiedByRetailerAt = editedAt),
                    CartItemFixture.create(brandToken = inStockOnlyBrandToken, preordered = true, quantity = 0L),
                ),
            ),
            brandCartWithLivePreorder(
                optedOutBrandToken,
                CartItemFixture.create(brandToken = optedOutBrandToken).copy(savedForLater = true, lastModifiedByRetailerAt = editedAt),
            ),
        )

        assertThat(result.lastModifiedAtByBrand).isEmpty()
        assertThat(groupingLoadRequests).containsExactly(listOf(optedOutBrandToken))
    }

    @Test
    fun `removed rows whose product option does not load are dropped`() {
        val brandToken = perShipDateBrandToken()
        seedRemoved(brandToken, lastModifiedByRetailerAt = clock.currentDateTime(), productOptionToken = Token.generate())

        val result = produce(brandCartWithLivePreorder(brandToken))

        assertThat(result.lastModifiedAtByBrand).isEmpty()
    }

    private fun perShipDateBrandToken(): Token<BRAND> {
        val brandToken = Token.generate<BRAND>()
        perShipDateBrandTokens.add(brandToken)
        return brandToken
    }

    private fun produce(vararg brandCarts: BrandCart): InactiveShipmentTimes {
        return inactiveShipmentTimesProducer.produces(
            brandCarts = brandCarts.toList(),
            validatedGetCartRequest = ValidatedGetCartRequestFixture.create(cartToken = cartToken),
            cartRetailer = CartRetailerFixture.create(),
            localeKey = LocaleKey.ENGLISH,
        )
    }

    private fun brandCartWithLivePreorder(brandToken: Token<BRAND>, vararg otherItems: CartItem): BrandCart {
        return BrandCartFixture.create(
            brandToken = brandToken,
            items = listOf(CartItemFixture.create(brandToken = brandToken, preordered = true)) + otherItems,
        )
    }

    private fun seedRemoved(
        brandToken: Token<BRAND>,
        lastModifiedByRetailerAt: DateTime?,
        checkedOutAt: DateTime? = null,
        quantity: Long = 0L,
        cartToken: Token<CART> = this.cartToken,
        productOptionToken: Token<PRODUCT_OPTION> = preorderOptionToken(brandToken),
    ): Token<CART_ITEM> {
        return cartItemDbSeeder.seed(
            cartToken = cartToken,
            brandToken = brandToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            lastModifiedByRetailerAt = lastModifiedByRetailerAt,
            checkedOutAt = checkedOutAt,
        )
    }

    private fun preorderOptionToken(brandToken: Token<BRAND>): Token<PRODUCT_OPTION> {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        brandTokenByPreorderOptionToken[productOptionToken] = brandToken
        return productOptionToken
    }

    private fun seedAcknowledgedAutoRemoval(cartItemToken: Token<CART_ITEM>) {
        transactor.callPrimary { session ->
            val resolution = dbCartItemIssueResolutionFactory.create(
                session = session,
                brandCartToken = Token.generate(),
                cartItemToken = cartItemToken,
                originalIssueReason = CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK,
                type = ResolutionType.ITEM_REMOVED,
                stringKey = "",
            )
            resolution.isReadyForCleanUp = true
            session.update(resolution)
        }
    }
}
