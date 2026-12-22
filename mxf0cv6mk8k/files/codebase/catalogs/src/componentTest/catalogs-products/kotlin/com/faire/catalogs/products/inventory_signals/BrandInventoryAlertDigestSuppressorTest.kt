package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.catalogs.persistence.queries.ProductInventoryStatusTransitionQueries
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestSuppressor.suppressionReasons
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_INVENTORY_STATUS_TRANSITION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private object BrandInventoryAlertDigestSuppressorTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class BrandInventoryAlertDigestSuppressorTest {

    @MiskTestModule
    private val module = BrandInventoryAlertDigestSuppressorTestModule

    @Inject
    private lateinit var dbInventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `newest pending row for a published out of stock product is not suppressed`() {
        val transition = seedPending(createProduct())

        assertThat(pendingTokens()).contains(transition)
        assertThat(suppressedReasons()).doesNotContainKey(transition)
    }

    @Test
    fun `older pending row for the same product is superseded`() {
        val product = createProduct()
        val older = seedPending(product)
        clock.advance(1, TimeUnit.MINUTES)
        val newer = seedPending(product)

        val reasons = suppressedReasons()

        assertThat(reasons[older]).isEqualTo(ProductInventoryStatusTransitionReason.SUPERSEDED)
        assertThat(pendingTokens()).contains(newer)
        assertThat(reasons).doesNotContainKey(newer)
    }

    @Test
    fun `recovered product is suppressed`() {
        val transition = seedPending(createProduct(currentStatus = ProductInventoryStatus.IN_STOCK))

        assertThat(suppressedReasons()[transition]).isEqualTo(ProductInventoryStatusTransitionReason.RECOVERED)
    }

    @Test
    fun `missing inventory signals row is not treated as recovered`() {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        val transition = seedPending(productToken)

        assertThat(pendingTokens()).contains(transition)
        assertThat(suppressedReasons()).doesNotContainKey(transition)
    }

    @Test
    fun `unknown inventory status is not treated as recovered`() {
        val transition = seedPending(createProduct(currentStatus = ProductInventoryStatus.UNKNOWN))

        assertThat(pendingTokens()).contains(transition)
        assertThat(suppressedReasons()).doesNotContainKey(transition)
    }

    @Test
    fun `unpublished product is suppressed`() {
        val transition = seedPending(createProduct(lifecycleState = LifecycleState.UNPUBLISHED))

        assertThat(suppressedReasons()[transition]).isEqualTo(ProductInventoryStatusTransitionReason.UNPUBLISHED)
    }

    @Test
    fun `fully backordered product is suppressed`() {
        val transition = seedPending(createProduct(backorderedUntil = clock.currentDateTime().plusDays(30)))

        assertThat(suppressedReasons()[transition]).isEqualTo(ProductInventoryStatusTransitionReason.BACKORDERED)
    }

    @Test
    fun `product alerted for the same status within seven days is suppressed`() {
        val product = createProduct()
        seedNotified(product, clock.currentDateTime())
        clock.advance(3, TimeUnit.DAYS)
        val transition = seedPending(product)

        assertThat(suppressedReasons()[transition]).isEqualTo(ProductInventoryStatusTransitionReason.DUPLICATE)
    }

    @Test
    fun `product alerted more than seven days ago is not suppressed`() {
        val product = createProduct()
        seedNotified(product, clock.currentDateTime())
        clock.advance(8, TimeUnit.DAYS)
        val transition = seedPending(product)

        assertThat(pendingTokens()).contains(transition)
        assertThat(suppressedReasons()).doesNotContainKey(transition)
    }

    @Test
    fun `pending transition older than max pending age is suppressed as stale`() {
        val transition = seedPending(createProduct())
        clock.advance(7, TimeUnit.HOURS)

        assertThat(suppressedReasons()[transition]).isEqualTo(ProductInventoryStatusTransitionReason.STALE)
    }

    @Test
    fun `cap-deferred transition is not stale immediately after the cap ends`() {
        val capEndsAt = clock.currentDateTime().plusHours(24)
        clock.advance(1, TimeUnit.HOURS)
        val transition = seedPending(createProduct())
        clock.advance(23, TimeUnit.HOURS)

        assertThat(suppressedReasons(capEndsAt = capEndsAt)).doesNotContainKey(transition)
    }

    @Test
    fun `cap-deferred transition delayed past max pending age after cap ends is suppressed as stale`() {
        val capEndsAt = clock.currentDateTime().plusHours(24)
        clock.advance(1, TimeUnit.HOURS)
        val transition = seedPending(createProduct())
        clock.advance(30, TimeUnit.HOURS)

        assertThat(suppressedReasons(capEndsAt = capEndsAt)[transition])
            .isEqualTo(ProductInventoryStatusTransitionReason.STALE)
    }

    @Test
    fun `transition created after an expired cap uses its own creation time for staleness`() {
        val capEndsAt = clock.currentDateTime()
        clock.advance(7, TimeUnit.HOURS)
        val transition = seedPending(createProduct())
        clock.advance(1, TimeUnit.HOURS)

        assertThat(suppressedReasons(capEndsAt = capEndsAt)).doesNotContainKey(transition)
    }

    @Test
    fun `aged transition is not suppressed when max pending age defaults to null`() {
        val transition = seedPending(createProduct())
        clock.advance(7, TimeUnit.HOURS)

        val reasons = transactor.callPrimary { session ->
            val pending = ProductInventoryStatusTransitionQueries.findPendingByBrandToken(
                session = session,
                brandToken = brand.token,
                maxResults = 500,
            )
            suppressionReasons(session, brand.token, pending, clock.currentDateTime())
                .mapKeys { (item, _) -> item.token }
        }

        assertThat(reasons).doesNotContainKey(transition)
    }

    private fun pendingTokens(): Set<Token<PRODUCT_INVENTORY_STATUS_TRANSITION>> =
        transactor.callPrimaryReadOnly { session ->
            ProductInventoryStatusTransitionQueries.findPendingByBrandToken(
                session = session,
                brandToken = brand.token,
                maxResults = 500,
            ).mapToSet { it.token }
        }

    private fun suppressedReasons(
        capEndsAt: DateTime? = null,
        maxPendingAgeHours: Int? = BrandInventoryAlertDigestConstants.MAX_PENDING_AGE_HOURS,
    ): Map<Token<PRODUCT_INVENTORY_STATUS_TRANSITION>, ProductInventoryStatusTransitionReason> =
        transactor.callPrimary { session ->
            val pending = ProductInventoryStatusTransitionQueries.findPendingByBrandToken(
                session = session,
                brandToken = brand.token,
                maxResults = 500,
            )
            suppressionReasons(session, brand.token, pending, clock.currentDateTime(), capEndsAt, maxPendingAgeHours)
                .mapKeys { (transition, _) -> transition.token }
        }

    private fun createProduct(
        currentStatus: ProductInventoryStatus = ProductInventoryStatus.OUT_OF_STOCK,
        lifecycleState: LifecycleState? = null,
        backorderedUntil: DateTime? = null,
    ): Token<PRODUCT> {
        val builder = productBuilderProvider.get()
        if (lifecycleState != null) {
            builder.setLifecycleState(lifecycleState)
        }
        if (backorderedUntil != null) {
            builder.setBackorderedUntilDate(backorderedUntil.millis)
        }
        val productToken = builder.build(brand).token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            dbInventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = currentStatus,
            )
        }
        return productToken
    }

    private fun seedPending(productToken: Token<PRODUCT>): Token<PRODUCT_INVENTORY_STATUS_TRANSITION> =
        transactor.callPrimary { session ->
            val transition = DbProductInventoryStatusTransition(
                brandToken = brand.token,
                productToken = productToken,
                fromStatus = ProductInventoryStatus.IN_STOCK,
                toStatus = ProductInventoryStatus.OUT_OF_STOCK,
                now = clock.currentDateTime(),
            )
            session.save(transition)
            transition.token
        }

    private fun seedNotified(productToken: Token<PRODUCT>, notifiedAt: DateTime) {
        transactor.callPrimary { session ->
            val transition = DbProductInventoryStatusTransition(
                brandToken = brand.token,
                productToken = productToken,
                fromStatus = ProductInventoryStatus.IN_STOCK,
                toStatus = ProductInventoryStatus.OUT_OF_STOCK,
                now = notifiedAt,
            )
            transition.markNotified(
                notifiedAt = notifiedAt,
                digestToken = "previous",
                reason = ProductInventoryStatusTransitionReason.SENT,
            )
            session.save(transition)
        }
    }
}
