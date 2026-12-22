package com.faire.carts.producers

import com.faire.carts.CartsAppConfig
import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbCart
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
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
import com.faire.proto.data.FulfilledByFaireStatusType
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import wisp.deployment.TESTING
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PaginatedBrandCartsProducerComponentTest {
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
        }
    }

    @Inject
    private lateinit var paginatedBrandCartsProducer: PaginatedBrandCartsProducer

    @Inject
    private lateinit var dbBrandCartFactory: DbBrandCart.Factory

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var transactor: Transactor

    private val cartToken = Token.generate<CART>()
    private val flaggedBrandToken = Token.generate<BRAND>()
    private val unflaggedBrandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        transactor.callPrimary { session ->
            DbCart.create(session = session, retailerToken = Token.generate(), now = clock.currentDateTime(), cartToken = cartToken)
        }
    }

    @Test
    fun `returns only the brands whose brand carts are flagged with an active removal`() {
        seedBrandCart(flaggedBrandToken, hasActiveRemovalResolution = true)
        seedBrandCart(unflaggedBrandToken, hasActiveRemovalResolution = false)

        assertThat(produceBrandTokensWithActiveRemovals()).containsExactly(flaggedBrandToken)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `returns a brand when any of its brand carts is flagged, whichever one is listed`(flagFirstBrandCart: Boolean) {
        seedBrandCart(flaggedBrandToken, hasActiveRemovalResolution = flagFirstBrandCart)
        seedBrandCart(flaggedBrandToken, hasActiveRemovalResolution = !flagFirstBrandCart)
        seedBrandCart(unflaggedBrandToken, hasActiveRemovalResolution = false)

        assertThat(produceBrandTokensWithActiveRemovals()).containsExactly(flaggedBrandToken)
    }

    private fun produceBrandTokensWithActiveRemovals(): Set<Token<BRAND>> {
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(
            cartToken = cartToken,
            brandTokens = listOf(flaggedBrandToken.id, unflaggedBrandToken.id),
        )

        return paginatedBrandCartsProducer.produces(validatedGetCartRequest, FilterArguments()).brandTokensWithActiveRemovals
    }

    private fun seedBrandCart(brandToken: Token<BRAND>, hasActiveRemovalResolution: Boolean) {
        transactor.callPrimary { session ->
            val brandCart = dbBrandCartFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = CartQueries.findByToken(session, cartToken),
                brandToken = brandToken,
                fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
            )
            brandCart.hasActiveRemovalResolution = hasActiveRemovalResolution
        }
    }
}
