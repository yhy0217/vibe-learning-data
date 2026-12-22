package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.CartItemDbSeeder
import com.faire.carts.CartsAppConfig
import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbCartItemIssueResolution
import com.faire.carts.replication.UpdateHasAvailableProductJobHandler
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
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
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.FulfilledByFaireStatusType
import com.google.inject.Provides
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AutoRemovedCartItemsWithoutProductFieldsProducerTest {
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
        }
    }

    @Inject
    private lateinit var autoRemovedCartItemsWithoutProductFieldsProducer: AutoRemovedCartItemsWithoutProductFieldsProducer

    @Inject
    private lateinit var cartItemDbSeeder: CartItemDbSeeder

    @Inject
    private lateinit var dbBrandCartFactory: DbBrandCart.Factory

    @Inject
    private lateinit var dbCartItemIssueResolutionFactory: DbCartItemIssueResolution.Factory

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var transactor: Transactor

    private val cartToken = Token.generate<CART>()
    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        transactor.callPrimary { session ->
            DbCart.create(session = session, retailerToken = Token.generate(), now = clock.currentDateTime(), cartToken = cartToken)
        }
    }

    @Test
    fun `returns zero quantity items with an active removal resolution, newest first`() {
        val brandCartToken = seedBrandCart(brandToken)
        val olderItem = seedCartItem(brandCartToken, addedHoursAgo = 2)
        val newerItem = seedCartItem(brandCartToken, addedHoursAgo = 1)
        seedResolution(brandCartToken, olderItem)
        seedResolution(brandCartToken, newerItem)

        assertThat(produce(brandToken)).containsExactly(newerItem, olderItem)
    }

    @Test
    fun `skips items without an active item removal`() {
        val brandCartToken = seedBrandCart(brandToken)
        val removedItem = seedCartItem(brandCartToken)
        seedResolution(brandCartToken, removedItem)

        seedCartItem(brandCartToken)
        seedResolution(brandCartToken, seedCartItem(brandCartToken), isReadyForCleanUp = true)
        seedResolution(brandCartToken, seedCartItem(brandCartToken), type = ResolutionType.PRICE_UPDATED)
        seedResolution(brandCartToken, seedCartItem(brandCartToken, quantity = 2L))
        seedResolution(brandCartToken, seedCartItem(brandCartToken, checkedOut = true))

        assertThat(produce(brandToken)).containsExactly(removedItem)
    }

    @Test
    fun `only returns items for the requested brands`() {
        val brandCartToken = seedBrandCart(brandToken)
        val removedItem = seedCartItem(brandCartToken)
        seedResolution(brandCartToken, removedItem)

        val otherBrandToken = Token.generate<BRAND>()
        val otherBrandCartToken = seedBrandCart(otherBrandToken)
        seedResolution(otherBrandCartToken, seedCartItem(otherBrandCartToken, brandToken = otherBrandToken))

        assertThat(produce(brandToken)).containsExactly(removedItem)
    }

    @Test
    fun `returns removed items from every brand cart of a requested brand in the cart`() {
        val firstBrandCartToken = seedBrandCart(brandToken)
        val secondBrandCartToken = seedBrandCart(brandToken)
        val firstItem = seedCartItem(firstBrandCartToken, addedHoursAgo = 2)
        val secondItem = seedCartItem(secondBrandCartToken, addedHoursAgo = 1)
        seedResolution(firstBrandCartToken, firstItem)
        seedResolution(secondBrandCartToken, secondItem)

        assertThat(produce(brandToken)).containsExactly(secondItem, firstItem)
    }

    @Test
    fun `returns removed items whose resolution has a stale or missing brand cart token`() {
        val brandCartToken = seedBrandCart(brandToken)
        val itemWithStaleResolution = seedCartItem(brandCartToken, addedHoursAgo = 2)
        val itemWithUnscopedResolution = seedCartItem(brandCartToken, addedHoursAgo = 1)
        seedResolution(Token.generate(), itemWithStaleResolution)
        seedResolution(null, itemWithUnscopedResolution)

        assertThat(produce(brandToken)).containsExactly(itemWithUnscopedResolution, itemWithStaleResolution)
    }

    @Test
    fun `returns nothing for side cart requests`() {
        val brandCartToken = seedBrandCart(brandToken)
        seedResolution(brandCartToken, seedCartItem(brandCartToken))

        assertThat(produce(brandToken, isSideCart = true)).isEmpty()
    }

    @Test
    fun `returns nothing when no requested brand cart is flagged with an active removal`() {
        val brandCartToken = seedBrandCart(brandToken)
        seedResolution(brandCartToken, seedCartItem(brandCartToken))

        assertThat(produce(brandToken, brandTokensWithActiveRemovals = setOf())).isEmpty()
    }

    private fun produce(
        vararg brandTokens: Token<BRAND>,
        brandTokensWithActiveRemovals: Set<Token<BRAND>> = brandTokens.toSet(),
        isSideCart: Boolean = false,
    ): List<Token<CART_ITEM>> {
        val paginatedBrandCartsData = PaginatedBrandCartsProducer.PaginatedBrandCartsData(
            brandCarts = brandTokens.map { BrandCartWithoutItemsField(brandCart = BrandCartFixture.create(brandToken = it)) },
            nextCursor = null,
            brandTokensWithActiveRemovals = brandTokensWithActiveRemovals,
        )
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(cartToken = cartToken, isSideCart = isSideCart)

        return autoRemovedCartItemsWithoutProductFieldsProducer.produces(paginatedBrandCartsData, validatedGetCartRequest)
            .map { it.cartItem!!.token!!.toToken<CART_ITEM>() }
    }

    private fun seedBrandCart(brandToken: Token<BRAND>): Token<BRAND_CART> {
        return transactor.callPrimary { session ->
            dbBrandCartFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = CartQueries.findByToken(session, cartToken),
                brandToken = brandToken,
                fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
            ).token
        }
    }

    private fun seedCartItem(
        brandCartToken: Token<BRAND_CART>,
        brandToken: Token<BRAND> = this.brandToken,
        quantity: Long = 0L,
        checkedOut: Boolean = false,
        addedHoursAgo: Int = 0,
    ): Token<CART_ITEM> {
        return cartItemDbSeeder.seed(
            cartToken = cartToken,
            brandToken = brandToken,
            brandCartToken = brandCartToken,
            quantity = quantity,
            checkedOutAt = if (checkedOut) clock.currentDateTime() else null,
            addedToCartAt = clock.currentDateTime().minusHours(addedHoursAgo),
        )
    }

    private fun seedResolution(
        brandCartToken: Token<BRAND_CART>?,
        cartItemToken: Token<CART_ITEM>,
        type: ResolutionType = ResolutionType.ITEM_REMOVED,
        isReadyForCleanUp: Boolean = false,
    ) {
        transactor.callPrimary { session ->
            val resolution = dbCartItemIssueResolutionFactory.create(
                session = session,
                brandCartToken = brandCartToken ?: Token.generate(),
                cartItemToken = cartItemToken,
                originalIssueReason = CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK,
                type = type,
                stringKey = "",
            )
            resolution.brandCartToken = brandCartToken
            resolution.isReadyForCleanUp = isReadyForCleanUp
        }
    }
}
