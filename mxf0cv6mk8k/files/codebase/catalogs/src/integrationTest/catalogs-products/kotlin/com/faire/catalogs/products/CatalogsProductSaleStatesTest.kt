package com.faire.catalogs.products

import com.faire.api.isIllegalArgumentException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.service.InternalProductManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.ProductUpdate
import com.faire.product.assertLifecycleState
import com.faire.product.blueOption
import com.faire.product.redOption
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductSaleStatesTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var internalProductManager: InternalProductManager

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `legacy state fields do not change sale state`() {
        val product = createRedBlueProduct()
        val backorderedDate = clock.currentDateTime().plusDays(7).millis

        val updatedProduct = brandUser.updateProduct(
            product.copy(
                lifecycleState = null,
                state = null,
                options = listOf(
                    product.redOption().copy(
                        lifecycleState = null,
                        state = null,
                        active = false,
                        deleted = false,
                        backorderedUntilDate = backorderedDate,
                    ),
                    product.blueOption().copy(
                        lifecycleState = null,
                        state = null,
                        active = false,
                        deleted = false,
                    ),
                ),
            ),
        ).product!!

        updatedProduct.assertLifecycleState(PUBLISHED)
        updatedProduct.redOption().assertLifecycleState(PUBLISHED)
        updatedProduct.blueOption().assertLifecycleState(PUBLISHED)
    }

    @Test
    fun `sale state field is ignored when setting is on`() {
        val product = createRedBlueProduct()
        val backorderedDate = clock.currentDateTime().plusDays(7).millis

        product.assertLifecycleState(PUBLISHED)
        product.redOption().assertLifecycleState(PUBLISHED)
        product.blueOption().assertLifecycleState(PUBLISHED)

        brandUser.updateProduct(
            product.copy(
                lifecycleState = null,
                state = NOT_FOR_SALE,
                options = listOf(
                    product.redOption().copy(
                        lifecycleState = null,
                        state = SALES_PAUSED,
                        active = null,
                        deleted = null,
                        backorderedUntilDate = backorderedDate,
                    ),
                    product.blueOption().copy(
                        lifecycleState = null,
                        state = NOT_FOR_SALE,
                        active = null,
                        deleted = null,
                    ),
                ),
            ),
        ).product!!
    }

    @Test
    fun `all legacy state fields are ignored`() {
        val product = createRedBlueProduct()
        val backorderedDate = clock.currentDateTime().plusDays(7).millis

        val backorderedProduct = brandUser.updateProduct(
            product.copy(
                lifecycleState = null,
                state = FOR_SALE,
                options = listOf(
                    product.redOption().copy(
                        lifecycleState = null,
                        state = SALES_PAUSED,
                        active = false,
                        deleted = false,
                        backorderedUntilDate = backorderedDate,
                    ),
                    product.blueOption().copy(
                        lifecycleState = null,
                        state = FOR_SALE,
                        active = false,
                        deleted = false,
                    ),
                ),
            ),
        ).product!!

        backorderedProduct.assertLifecycleState(PUBLISHED)
        backorderedProduct.redOption().assertLifecycleState(PUBLISHED)
        backorderedProduct.blueOption().assertLifecycleState(PUBLISHED)
    }

    @Test
    fun `internal methods throw is active or deleted is present`() {
        val product = createRedBlueProduct().toBrandProductUpdate()

        val updateProductRequest1 = ProductUpdate(
            product.copy(
                lifecycleState = null,
                state = FOR_SALE,
            ),
            listOf(),
            listOf(),
            clearExpectedShipDate = false,
            clearOrderByDate = false,
        )
        transactor.callPrimary { session ->
            assertThatThrownBy {
                internalProductManager.updateProductInSessionInternal(session, updateProductRequest1, ProductCreationSource.UNKNOWN)
            }.isIllegalArgumentException("Internal requests must provide LifecycleState!")
        }

        val updateProductRequest2 = ProductUpdate(
            product.copy(
                lifecycleState = null,
                state = FOR_SALE,
            ),
            listOf(),
            listOf(
                product.redOption().copy(
                    lifecycleState = null,
                    state = FOR_SALE,
                ),
            ),
            clearExpectedShipDate = false,
            clearOrderByDate = false,
        )
        transactor.callPrimary { session ->
            assertThatThrownBy {
                internalProductManager.updateProductInSessionInternal(session, updateProductRequest2, ProductCreationSource.UNKNOWN)
            }.isIllegalArgumentException("Internal requests must provide LifecycleState!")
        }

        val updateProductRequest3 = ProductUpdate(
            product.copy(
                lifecycleState = null,
                state = null,
            ),
            listOf(),
            listOf(
                product.redOption().copy(
                    lifecycleState = null,
                    state = FOR_SALE,
                ),
            ),
            clearExpectedShipDate = false,
            clearOrderByDate = false,
        )
        transactor.callPrimary { session ->
            assertThatThrownBy {
                internalProductManager.updateProductInSessionInternal(session, updateProductRequest3, ProductCreationSource.UNKNOWN)
            }.isIllegalArgumentException("Internal requests must provide LifecycleState!")
        }

        val updateProductRequest4 = ProductUpdate(
            product.copy(
                lifecycleState = PUBLISHED,
                state = FOR_SALE,
            ),
            listOf(),
            listOf(
                product.redOption().copy(
                    lifecycleState = PUBLISHED,
                    state = FOR_SALE,
                ),
            ),
            clearExpectedShipDate = false,
            clearOrderByDate = false,
        )
        transactor.callPrimary { session ->
            internalProductManager.updateProductInSessionInternal(session, updateProductRequest4, ProductCreationSource.UNKNOWN)
        }
    }

    private fun createRedBlueProduct(): Product {
        val product = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .addVariations("colour", "red", "blue")
            .build(brand)

        product.assertLifecycleState(PUBLISHED)
        product.redOption().assertLifecycleState(PUBLISHED)
        product.blueOption().assertLifecycleState(PUBLISHED)

        return product
    }
}
