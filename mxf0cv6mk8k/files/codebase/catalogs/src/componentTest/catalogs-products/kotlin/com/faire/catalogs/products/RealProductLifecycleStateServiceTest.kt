package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OPTION_SHIP_DATE_DAYS = 30
private const val OPTION_SHIP_WINDOW_DAYS = 5

private object RealProductLifecycleStateServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RealProductLifecycleStateServiceTest {
    @MiskTestModule
    private val module = Modules.override(RealProductLifecycleStateServiceTestModule).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productLifecycleStateService: ProductLifecycleStateService

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `updateProductStatesByToken populates the change source context with the caller-supplied source`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        productChangeSourceContext.reset()

        productLifecycleStateService.updateProductStatesByToken(
            listOf(productToken),
            UNPUBLISHED,
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.findByToken(session, productToken).states.lifecycleState)
                .isEqualTo(UNPUBLISHED)
        }

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            null, // cleaned after update
        )
    }

    @Test
    fun `updateProductLifecycleState to draft recomputes product orderability from published preorder options`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionShipDate = clock.currentDateTime().plusDays(OPTION_SHIP_DATE_DAYS)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbOption = dbProduct.getNonDeletedOptions().single()
            dbOption.states.lifecycleState = PUBLISHED
            dbOption.orderability.orderabilityType = PREORDER
            dbOption.orderability.expectedShipDate = optionShipDate
            dbOption.orderability.expectedShipWindowDays = OPTION_SHIP_WINDOW_DAYS
            session.update(dbOption)

            dbProduct.orderability.isPreorderable = false
            dbProduct.orderability.expectedShipDate = null
            dbProduct.orderability.expectedShipWindowDays = null
            session.update(dbProduct)

            productLifecycleStateService.updateProductLifecycleState(
                session = session,
                dbProduct = dbProduct,
                state = DRAFT,
                shouldNotifyBackInStock = false,
                productCreationSource = null,
            )

            with(dbProduct) {
                assertThat(states.lifecycleState).isEqualTo(DRAFT)
                assertThat(orderability.isPreorderable).isTrue()
                assertThat(orderability.expectedShipDate).isEqualTo(optionShipDate.setTimeForPreorderDates())
                assertThat(orderability.expectedShipWindowDays).isEqualTo(OPTION_SHIP_WINDOW_DAYS)
            }
        }
    }
}
