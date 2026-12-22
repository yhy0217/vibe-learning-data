package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.BrandInventoryAlertEvent
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.queries.ProductInventoryStatusTransitionQueries
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertEventBuilder.buildEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private object BrandInventoryAlertEventBuilderTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class BrandInventoryAlertEventBuilderTest {

    @MiskTestModule
    private val module = BrandInventoryAlertEventBuilderTestModule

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
    fun `products are ranked by thirty day gmv with names and the oldest change time`() {
        val firstChangedAt = clock.currentDateTime()
        val low = seedPending(createProduct(name = "Low", gmv30d = 10.0), ProductInventoryStatus.OUT_OF_STOCK)
        clock.advance(5, TimeUnit.MINUTES)
        val high = seedPending(createProduct(name = "High", gmv30d = 50.0), ProductInventoryStatus.LOW_STOCK)
        clock.advance(5, TimeUnit.MINUTES)
        val mid = seedPending(createProduct(name = "Mid", gmv30d = 30.0), ProductInventoryStatus.OUT_OF_STOCK)

        val event = requireNotNull(build())

        assertThat(event.brandToken).isEqualTo(brand.token)
        assertThat(event.digestToken).isEqualTo("digest")
        assertThat(event.products).containsExactly(
            BrandInventoryAlertEvent.Product(high, "High", BrandInventoryAlertEvent.Status.LOW_STOCK),
            BrandInventoryAlertEvent.Product(mid, "Mid", BrandInventoryAlertEvent.Status.OUT_OF_STOCK),
            BrandInventoryAlertEvent.Product(low, "Low", BrandInventoryAlertEvent.Status.OUT_OF_STOCK),
        )
        assertThat(event.oldestStatusChangedAt.millis).isEqualTo(firstChangedAt.millis)
    }

    @Test
    fun `products with equal gmv are ordered by change time`() {
        val first = seedPending(createProduct(name = "First", gmv30d = 0.0), ProductInventoryStatus.OUT_OF_STOCK)
        clock.advance(1, TimeUnit.MINUTES)
        val second = seedPending(createProduct(name = "Second", gmv30d = 0.0), ProductInventoryStatus.OUT_OF_STOCK)

        assertThat(requireNotNull(build()).products.map { it.productToken }).containsExactly(first, second)
    }

    @Test
    fun `transitions for deleted products are skipped`() {
        val existing = seedPending(createProduct(name = "Still here", gmv30d = 1.0), ProductInventoryStatus.OUT_OF_STOCK)
        seedPendingForMissingProduct()

        val event = requireNotNull(build())

        assertThat(event.products.map { it.productToken }).containsExactly(existing)
    }

    @Test
    fun `multiple pending transitions for one product keep only the latest`() {
        val product = createProduct(name = "Once", gmv30d = 5.0)
        val firstChangedAt = clock.currentDateTime()
        seedPending(product, ProductInventoryStatus.OUT_OF_STOCK)
        clock.advance(1, TimeUnit.MINUTES)
        seedPending(product, ProductInventoryStatus.LOW_STOCK)

        val event = requireNotNull(build())

        assertThat(event.products).hasSize(1)
        assertThat(event.products.single().status).isEqualTo(BrandInventoryAlertEvent.Status.LOW_STOCK)
        assertThat(event.oldestStatusChangedAt.millis).isEqualTo(firstChangedAt.millis)
    }

    @Test
    fun `soft deleted products are skipped`() {
        val published = seedPending(createProduct(name = "Published", gmv30d = 1.0), ProductInventoryStatus.OUT_OF_STOCK)
        val deleted = createProduct(name = "Deleted", gmv30d = 1.0, lifecycleState = LifecycleState.SOFT_DELETED)
        seedPending(deleted, ProductInventoryStatus.OUT_OF_STOCK)

        val event = requireNotNull(build())

        assertThat(event.products.map { it.productToken }).containsExactly(published)
    }

    @Test
    fun `returns null when every alertable product was deleted`() {
        seedPendingForMissingProduct()

        assertThat(build()).isNull()
    }

    @Test
    fun `returns null for an empty alertable list`() {
        assertThat(
            transactor.callPrimary { session ->
                buildEvent(session, brand.token, "digest", listOf())
            },
        ).isNull()
    }

    private fun build(): BrandInventoryAlertEvent? = transactor.callPrimary { session ->
        val pending = ProductInventoryStatusTransitionQueries.findPendingByBrandToken(
            session = session,
            brandToken = brand.token,
            maxResults = 500,
        )
        buildEvent(session, brand.token, "digest", pending)
    }

    private fun createProduct(
        name: String,
        gmv30d: Double,
        lifecycleState: LifecycleState? = null,
    ): Token<PRODUCT> {
        val builder = productBuilderProvider.get().setName(name)
        if (lifecycleState != null) {
            builder.setLifecycleState(lifecycleState)
        }
        val product = builder.build(brand)
        transactor.callPrimary { session ->
            product.options.forEach { option ->
                session.save(
                    DbCatalogProductOptionGmv(
                        productOptionToken = option.token!!.toToken(),
                        last180DGmv = gmv30d,
                        last30DGmv = gmv30d,
                    ),
                )
            }
        }
        return product.token!!.toToken()
    }

    private fun seedPending(productToken: Token<PRODUCT>, toStatus: ProductInventoryStatus): Token<PRODUCT> {
        seedTransition(productToken, toStatus)
        return productToken
    }

    private fun seedPendingForMissingProduct() {
        seedTransition(Token.generate(), ProductInventoryStatus.OUT_OF_STOCK)
    }

    private fun seedTransition(productToken: Token<PRODUCT>, toStatus: ProductInventoryStatus) {
        transactor.callPrimary { session ->
            session.save(
                DbProductInventoryStatusTransition(
                    brandToken = brand.token,
                    productToken = productToken,
                    fromStatus = ProductInventoryStatus.IN_STOCK,
                    toStatus = toStatus,
                    now = clock.currentDateTime(),
                ),
            )
        }
    }
}
