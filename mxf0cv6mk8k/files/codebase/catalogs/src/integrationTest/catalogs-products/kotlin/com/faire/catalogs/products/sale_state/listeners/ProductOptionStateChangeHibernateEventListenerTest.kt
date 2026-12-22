package com.faire.catalogs.products.sale_state.listeners

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.PurchasabilityStatus
import com.faire.catalogs.persistence.queries.CatalogProductOptionPurchasabilityTrackingQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.getOption
import com.faire.proto.data.Product
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductVariation
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductOptionStateChangeHibernateEventListenerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUser: BrandUserTester

    private lateinit var brand: BrandEvent

    private lateinit var product: Product

    private lateinit var redOptionToken: Token<PRODUCT_OPTION>

    private lateinit var blueOptionToken: Token<PRODUCT_OPTION>

    private lateinit var greenOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        product = createProduct()
        redOptionToken = product.getOption("Red").token!!.toToken() // For Sale at creation
        blueOptionToken = product.getOption("Blue").token!!.toToken() // Not For Sale at creation
        greenOptionToken = product.getOption("Green").token!!.toToken() // For Sale at creation
    }

    @Test
    @RunJobs
    fun `when option state changes from FOR_SALE to SALES_PAUSED, purchasability tracking is created`() {
        assertSaleState(redOptionToken, FOR_SALE)

        pauseSalesForOption(redOptionToken)

        assertSaleState(redOptionToken, SALES_PAUSED)
        assertPurchasabilityTracking(
            optionToken = redOptionToken,
            becameUnpurchasableAt = clock.currentDateTime(),
            becamePurchasableAt = null,
            expectedStatus = PurchasabilityStatus.UNPURCHASABLE,
        )
    }

    @Test
    @RunJobs
    fun `when option state changes from SALES_PAUSED to FOR_SALE, existing purchasability tracking is updated with purchasable time`() {
        assertSaleState(redOptionToken, FOR_SALE)

        pauseSalesForOption(redOptionToken)

        assertSaleState(redOptionToken, SALES_PAUSED)

        val expectedBecameUnpurchasableAt = clock.currentDateTime()
        assertPurchasabilityTracking(
            optionToken = redOptionToken,
            becameUnpurchasableAt = expectedBecameUnpurchasableAt,
            becamePurchasableAt = null,
            expectedStatus = PurchasabilityStatus.UNPURCHASABLE,
        )

        clock.advance(1, TimeUnit.SECONDS)
        resumeSalesForOption(redOptionToken)

        assertSaleState(redOptionToken, FOR_SALE)
        assertPurchasabilityTracking(
            optionToken = redOptionToken,
            becameUnpurchasableAt = expectedBecameUnpurchasableAt,
            becamePurchasableAt = clock.currentDateTime(),
            expectedStatus = PurchasabilityStatus.PURCHASABLE,
        )
    }

    @Test
    @RunJobs
    fun `when option state changes from SALES_PAUSED to NOT_FOR_SALE or vice-versa, purchasability tracking is not created`() {
        assertSaleState(blueOptionToken, NOT_FOR_SALE)

        pauseSalesForOption(blueOptionToken)
        assertSaleState(blueOptionToken, SALES_PAUSED)
        assertPurchasabilityTrackingIsNotCreated(blueOptionToken)

        markOptionNotForSale(blueOptionToken)
        assertSaleState(blueOptionToken, NOT_FOR_SALE)
        assertPurchasabilityTrackingIsNotCreated(blueOptionToken)
    }

    @Test
    @RunJobs
    fun `purchasability tracking is not created or updated for DELETED events`() {
        assertSaleState(redOptionToken, FOR_SALE)
        assertSaleState(blueOptionToken, NOT_FOR_SALE)

        pauseSalesForOption(greenOptionToken)
        assertSaleState(greenOptionToken, SALES_PAUSED)
        val updatedAtBeforeDelete = assertPurchasabilityTracking(
            greenOptionToken,
            becameUnpurchasableAt = clock.currentDateTime(),
            becamePurchasableAt = null,
            expectedStatus = PurchasabilityStatus.UNPURCHASABLE,
        )

        brandUser.deleteProduct(product.token!!)

        assertSaleState(redOptionToken, DELETED)
        assertSaleState(blueOptionToken, DELETED)
        assertSaleState(greenOptionToken, DELETED)
        assertPurchasabilityTrackingIsNotCreated(redOptionToken)
        assertPurchasabilityTrackingIsNotCreated(blueOptionToken)

        val updatedAtAfterDelete = assertPurchasabilityTracking(
            greenOptionToken,
            becameUnpurchasableAt = clock.currentDateTime(),
            becamePurchasableAt = null,
            expectedStatus = PurchasabilityStatus.UNPURCHASABLE,
        )
        assertThat(updatedAtAfterDelete).isEqualTo(updatedAtBeforeDelete)
    }

    @Test
    @RunJobs
    fun `when option is updated that does not result in state change, purchasability tracking is not created`() {
        assertSaleState(redOptionToken, FOR_SALE)

        brandUser.updateProduct(
            product.copy(
                name = "Updated Product Name",
            ),
        )

        assertSaleState(redOptionToken, FOR_SALE)
        assertPurchasabilityTrackingIsNotCreated(redOptionToken)
    }

    private fun pauseSalesForOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.setSalesPaused(clock, backorderedDate = null)
        }
    }

    private fun markOptionNotForSale(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.notForSale()
        }
    }

    private fun resumeSalesForOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.setForSale()
        }
    }

    private fun assertSaleState(optionToken: Token<PRODUCT_OPTION>, expectedState: Product.State) {
        transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            assertThat(dbOption.states.state).isEqualTo(expectedState)
        }
    }

    private fun assertPurchasabilityTracking(
        optionToken: Token<PRODUCT_OPTION>,
        becameUnpurchasableAt: DateTime?,
        becamePurchasableAt: DateTime?,
        expectedStatus: PurchasabilityStatus,
    ): DateTime {
        return transactor.callPrimaryReadOnly { session ->
            val purchasabilityTracking = CatalogProductOptionPurchasabilityTrackingQueries
                .findByProductOptionToken(session, optionToken)
            assertThat(purchasabilityTracking).isNotNull()
            assertThat(purchasabilityTracking!!.lastBecameUnpurchasableAt).isEqualTo(becameUnpurchasableAt)
            assertThat(purchasabilityTracking.lastBecamePurchasableAt).isEqualTo(becamePurchasableAt)
            assertThat(purchasabilityTracking.purchasabilityStatus).isEqualTo(expectedStatus)

            purchasabilityTracking.updatedAt
        }
    }

    private fun assertPurchasabilityTrackingIsNotCreated(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimaryReadOnly { session ->
            val purchasabilityTracking = CatalogProductOptionPurchasabilityTrackingQueries
                .findByProductOptionToken(session, optionToken)
            assertThat(purchasabilityTracking).isNull()
        }
    }

    private fun createProduct(): Product {
        return productBuilderProvider.get()
            .setName("Test Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
            ) {
                lifecycleState(Product.LifecycleState.UNPUBLISHED)
                state(NOT_FOR_SALE)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Green")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)
    }
}
