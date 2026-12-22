package com.faire.catalogs.products

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.catalogs.products.sale_state.service.ProductSaleStateManager
import com.faire.catalogs.products.service.ProductOrderabilityCalculator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductSaleAndOrderabilityRecomputerTest {
    private val productSaleStateManager = mockk<ProductSaleStateManager>()
    private val productOrderabilityCalculator = mockk<ProductOrderabilityCalculator>()
    private val session = mockk<WriteSession>()
    private val dbProduct = mockk<DbCatalogProduct>()
    private val recomputer = ProductSaleAndOrderabilityRecomputer(
        productSaleStateManager,
        productOrderabilityCalculator,
    )

    @Test
    fun `includes orderability updates when sale state is unchanged`() {
        givenProduct(lifecycleState = LifecycleState.PUBLISHED)
        every {
            productSaleStateManager.recomputeProductSaleState(session, dbProduct, true)
        } returns ProductUpdateStatus.NoUpdates
        every {
            productOrderabilityCalculator.maybeRecomputeProductOrderabilityFields(session, dbProduct)
        } returns ProductUpdateStatus.OnlyProductUpdates

        val status = recomputer.recompute(session, dbProduct, shouldNotifyBackInStock = true)

        assertThat(status.hasProductUpdates).isTrue()
    }

    @Test
    fun `includes sale state updates when orderability is unchanged`() {
        givenProduct(lifecycleState = LifecycleState.PUBLISHED)
        every {
            productSaleStateManager.recomputeProductSaleState(session, dbProduct, false)
        } returns ProductUpdateStatus.OnlyProductUpdates
        every {
            productOrderabilityCalculator.maybeRecomputeProductOrderabilityFields(session, dbProduct)
        } returns ProductUpdateStatus.NoUpdates

        val status = recomputer.recompute(session, dbProduct, shouldNotifyBackInStock = false)

        assertThat(status.hasProductUpdates).isTrue()
    }

    @Test
    fun `includes orderability when product is draft`() {
        givenProduct(lifecycleState = LifecycleState.DRAFT, state = State.NOT_FOR_SALE)
        every {
            productSaleStateManager.recomputeProductSaleState(session, dbProduct, true)
        } returns ProductUpdateStatus.NoUpdates
        every {
            productOrderabilityCalculator.maybeRecomputeProductOrderabilityFields(session, dbProduct)
        } returns ProductUpdateStatus.OnlyProductUpdates

        val status = recomputer.recompute(session, dbProduct, shouldNotifyBackInStock = true)

        assertThat(status.hasProductUpdates).isTrue()
    }

    @Test
    fun `skips orderability when product is unpublished`() {
        givenProduct(lifecycleState = LifecycleState.UNPUBLISHED)
        every {
            productSaleStateManager.recomputeProductSaleState(session, dbProduct, false)
        } returns ProductUpdateStatus.OnlyProductUpdates

        val status = recomputer.recompute(session, dbProduct, shouldNotifyBackInStock = false)

        assertThat(status).isEqualTo(ProductUpdateStatus.OnlyProductUpdates)
    }

    @Test
    fun `skips orderability when product is custom`() {
        givenProduct(isCustom = true, lifecycleState = LifecycleState.PUBLISHED)
        every {
            productSaleStateManager.recomputeProductSaleState(session, dbProduct, false)
        } returns ProductUpdateStatus.NoUpdates

        val status = recomputer.recompute(session, dbProduct, shouldNotifyBackInStock = false)

        assertThat(status).isEqualTo(ProductUpdateStatus.NoUpdates)
    }

    @Test
    fun `skips orderability when product is deleted`() {
        givenProduct(isDeleted = true, lifecycleState = LifecycleState.PUBLISHED)
        every {
            productSaleStateManager.recomputeProductSaleState(session, dbProduct, false)
        } returns ProductUpdateStatus.NoUpdates

        val status = recomputer.recompute(session, dbProduct, shouldNotifyBackInStock = false)

        assertThat(status).isEqualTo(ProductUpdateStatus.NoUpdates)
    }

    @Test
    fun `skips orderability when product is not for sale`() {
        givenProduct(lifecycleState = LifecycleState.PUBLISHED, state = State.NOT_FOR_SALE)
        every {
            productSaleStateManager.recomputeProductSaleState(session, dbProduct, false)
        } returns ProductUpdateStatus.NoUpdates

        val status = recomputer.recompute(session, dbProduct, shouldNotifyBackInStock = false)

        assertThat(status).isEqualTo(ProductUpdateStatus.NoUpdates)
    }

    private fun givenProduct(
        isCustom: Boolean = false,
        isDeleted: Boolean = false,
        lifecycleState: LifecycleState,
        state: State = State.FOR_SALE,
    ) {
        every { dbProduct.isCustom } returns isCustom
        every { dbProduct.states.isDeleted } returns isDeleted
        every { dbProduct.states.lifecycleState } returns lifecycleState
        every { dbProduct.states.state } returns state
    }
}
