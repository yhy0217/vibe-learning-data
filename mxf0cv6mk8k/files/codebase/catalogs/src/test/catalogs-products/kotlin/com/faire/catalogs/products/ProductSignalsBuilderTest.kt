package com.faire.catalogs.products

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.products.search.query.service.IndexedProductSignalsHit
import com.faire.catalogs.products.service.ProductSignalsBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.product.ProductInventoryStatus as ProtoProductInventoryStatus

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductSignalsBuilderTest {

    @Test
    fun `builds entry with all four fields when indexed signal and GMV both present`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to eligibleHit(
                    inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                    isSellingFast = true,
                    totalAvailableQuantity = 5L,
                ),
            ),
            gmv30dByToken = mapOf(token to 123.45),
        )

        val signals = result.getValue(token.id)
        assertThat(signals.inventoryStatus).isEqualTo(ProtoProductInventoryStatus.LOW_STOCK)
        assertThat(signals.isSellingFast).isTrue()
        assertThat(signals.totalAvailableQuantity).isEqualTo(5)
        assertThat(signals.recentSalesL30d).isEqualTo(FaireMoney(amountCents = 12345L, currency = "USD"))
    }

    @Test
    fun `builds entry with only recentSalesL30d when indexed signal absent`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(),
            gmv30dByToken = mapOf(token to 50.0),
        )

        val signals = result.getValue(token.id)
        assertThat(signals.inventoryStatus).isNull()
        assertThat(signals.isSellingFast).isNull()
        assertThat(signals.totalAvailableQuantity).isNull()
        assertThat(signals.recentSalesL30d).isEqualTo(FaireMoney(amountCents = 5000L, currency = "USD"))
    }

    @Test
    fun `drops products with only IN_STOCK status and no other signal`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to IndexedProductSignalsHit(
                    inventoryStatus = ProductInventoryStatus.IN_STOCK,
                    isSellingFast = false,
                    totalAvailableQuantity = null,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `drops products with only UNKNOWN status and no other signal`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to IndexedProductSignalsHit(
                    inventoryStatus = ProductInventoryStatus.UNKNOWN,
                    isSellingFast = false,
                    totalAvailableQuantity = null,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps product with OUT_OF_STOCK only`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to IndexedProductSignalsHit(
                    inventoryStatus = ProductInventoryStatus.OUT_OF_STOCK,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        val signals = result.getValue(token.id)
        assertThat(signals.inventoryStatus).isEqualTo(ProtoProductInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `sends isSellingFast as null when false`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to eligibleHit(
                    inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                    isSellingFast = false,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result.getValue(token.id).isSellingFast).isNull()
    }

    @Test
    fun `keeps entry when totalAvailableQuantity is zero`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to IndexedProductSignalsHit(
                    inventoryStatus = ProductInventoryStatus.IN_STOCK,
                    totalAvailableQuantity = 0L,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        val signals = result.getValue(token.id)
        assertThat(signals.totalAvailableQuantity).isEqualTo(0)
    }

    @Test
    fun `rounds GMV cents to nearest instead of truncating IEEE-754 representation error`() {
        val token = Token.generate<PRODUCT>()
        // 0.29 cannot be represented exactly in IEEE-754; 0.29 * 100 evaluates to ~28.9999...,
        // which would silently truncate to 28 cents with `.toLong()`.
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(),
            gmv30dByToken = mapOf(token to 0.29),
        )

        val signals = result.getValue(token.id)
        assertThat(signals.recentSalesL30d).isEqualTo(FaireMoney(amountCents = 29L, currency = "USD"))
    }

    @Test
    fun `merges indexed signal entries and GMV-only entries`() {
        val withSignal = Token.generate<PRODUCT>()
        val withGmvOnly = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                withSignal to eligibleHit(inventoryStatus = ProductInventoryStatus.LOW_STOCK),
            ),
            gmv30dByToken = mapOf(withGmvOnly to 10.0),
        )

        assertThat(result.keys).containsExactlyInAnyOrder(withSignal.id, withGmvOnly.id)
    }

    @Test
    fun `drops LOW_STOCK signal for unpublished product`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to eligibleHit(inventoryStatus = ProductInventoryStatus.LOW_STOCK).copy(
                    lifecycleState = Product.LifecycleState.UNPUBLISHED,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `drops LOW_STOCK signal for preorderable product`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to eligibleHit(inventoryStatus = ProductInventoryStatus.LOW_STOCK).copy(
                    preorderable = true,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `drops LOW_STOCK signal for allowSalesWhenOutOfStock product`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to eligibleHit(inventoryStatus = ProductInventoryStatus.LOW_STOCK).copy(
                    allowSalesWhenOutOfStock = true,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `drops LOW_STOCK signal for SALES_PAUSED product`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to eligibleHit(inventoryStatus = ProductInventoryStatus.LOW_STOCK).copy(
                    state = Product.State.SALES_PAUSED,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps LOW_STOCK signal for eligible product`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to eligibleHit(inventoryStatus = ProductInventoryStatus.LOW_STOCK),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result.getValue(token.id).inventoryStatus).isEqualTo(ProtoProductInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `keeps OUT_OF_STOCK signal regardless of eligibility fields - accepted mismatch`() {
        // OUT_OF_STOCK chip is state-driven, not signal-driven; the alignment story is
        // different. We intentionally don't filter the OOS badge by eligibility.
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to IndexedProductSignalsHit(
                    inventoryStatus = ProductInventoryStatus.OUT_OF_STOCK,
                    lifecycleState = Product.LifecycleState.DRAFT,
                    state = Product.State.NOT_FOR_SALE,
                    allowSalesWhenOutOfStock = true,
                    preorderable = true,
                ),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result.getValue(token.id).inventoryStatus).isEqualTo(ProtoProductInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `keeps IN_STOCK signal regardless of eligibility fields when paired with another signal`() {
        // IN_STOCK alone is dropped by hasInterestingSignal (existing behavior). Pair it with a
        // GMV value to keep the entry, then assert IN_STOCK survives the eligibility filter.
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to IndexedProductSignalsHit(
                    inventoryStatus = ProductInventoryStatus.IN_STOCK,
                    lifecycleState = Product.LifecycleState.DRAFT,
                    state = Product.State.NOT_FOR_SALE,
                ),
            ),
            gmv30dByToken = mapOf(token to 1.0),
        )

        assertThat(result.getValue(token.id).inventoryStatus).isEqualTo(ProtoProductInventoryStatus.IN_STOCK)
    }

    @Test
    fun `drops isSellingFast for SALES_PAUSED product`() {
        val token = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                token to eligibleHit(isSellingFast = true).copy(state = Product.State.SALES_PAUSED),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps isSellingFast for preorderable and allowSalesWhenOutOfStock products`() {
        // SELLING_FAST chip eligibility intentionally only checks lifecycle + state, not preorder
        // / OOS toggle (unlike LOW_STOCK). Pin that asymmetry so it stays intentional.
        val preorderable = Token.generate<PRODUCT>()
        val oversellable = Token.generate<PRODUCT>()
        val result = ProductSignalsBuilder.build(
            indexedSignalsByToken = mapOf(
                preorderable to eligibleHit(isSellingFast = true).copy(preorderable = true),
                oversellable to eligibleHit(isSellingFast = true).copy(allowSalesWhenOutOfStock = true),
            ),
            gmv30dByToken = mapOf(),
        )

        assertThat(result.getValue(preorderable.id).isSellingFast).isTrue()
        assertThat(result.getValue(oversellable.id).isSellingFast).isTrue()
    }

    @Test
    fun `buildForSingleProduct maps signal row for eligible product`() {
        val signals = ProductSignalsBuilder.buildForSingleProduct(
            inventoryStatus = ProductInventoryStatus.LOW_STOCK,
            isSellingFast = true,
            product = eligibleProduct(),
        )

        with(signals!!) {
            assertThat(inventoryStatus).isEqualTo(ProtoProductInventoryStatus.LOW_STOCK)
            assertThat(isSellingFast).isTrue()
            assertThat(totalAvailableQuantity).isNull()
            assertThat(recentSalesL30d).isNull()
        }
    }

    @Test
    fun `buildForSingleProduct returns null when product has no signal row`() {
        val signals = ProductSignalsBuilder.buildForSingleProduct(
            inventoryStatus = null,
            isSellingFast = false,
            product = eligibleProduct(),
        )

        assertThat(signals).isNull()
    }

    @Test
    fun `buildForSingleProduct suppresses LOW_STOCK for preorderable product`() {
        val signals = ProductSignalsBuilder.buildForSingleProduct(
            inventoryStatus = ProductInventoryStatus.LOW_STOCK,
            isSellingFast = false,
            product = eligibleProduct(preorderable = true),
        )

        assertThat(signals).isNull()
    }

    @Test
    fun `buildForSingleProduct suppresses LOW_STOCK for allowSalesWhenOutOfStock product`() {
        val signals = ProductSignalsBuilder.buildForSingleProduct(
            inventoryStatus = ProductInventoryStatus.LOW_STOCK,
            isSellingFast = false,
            product = eligibleProduct(allowSalesWhenOutOfStock = true),
        )

        assertThat(signals).isNull()
    }

    @Test
    fun `buildForSingleProduct returns null for IN_STOCK-only signal`() {
        val signals = ProductSignalsBuilder.buildForSingleProduct(
            inventoryStatus = ProductInventoryStatus.IN_STOCK,
            isSellingFast = false,
            product = eligibleProduct(),
        )

        assertThat(signals).isNull()
    }

    @Test
    fun `buildForSingleProduct keeps OUT_OF_STOCK regardless of eligibility fields`() {
        val signals = ProductSignalsBuilder.buildForSingleProduct(
            inventoryStatus = ProductInventoryStatus.OUT_OF_STOCK,
            isSellingFast = false,
            product = eligibleProduct(
                lifecycleState = Product.LifecycleState.DRAFT,
                state = Product.State.NOT_FOR_SALE,
                allowSalesWhenOutOfStock = true,
                preorderable = true,
            ),
        )

        assertThat(signals!!.inventoryStatus).isEqualTo(ProtoProductInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `buildForSingleProduct keeps isSellingFast for preorderable product`() {
        val signals = ProductSignalsBuilder.buildForSingleProduct(
            inventoryStatus = null,
            isSellingFast = true,
            product = eligibleProduct(preorderable = true),
        )

        assertThat(signals!!.isSellingFast).isTrue()
    }

    private fun eligibleHit(
        inventoryStatus: ProductInventoryStatus? = null,
        isSellingFast: Boolean = false,
        totalAvailableQuantity: Long? = null,
    ): IndexedProductSignalsHit = IndexedProductSignalsHit(
        inventoryStatus = inventoryStatus,
        isSellingFast = isSellingFast,
        totalAvailableQuantity = totalAvailableQuantity,
        lifecycleState = Product.LifecycleState.PUBLISHED,
        state = Product.State.FOR_SALE,
        allowSalesWhenOutOfStock = false,
        preorderable = false,
    )

    private fun eligibleProduct(
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        state: Product.State = Product.State.FOR_SALE,
        allowSalesWhenOutOfStock: Boolean = false,
        preorderable: Boolean = false,
    ): Product = Product(
        lifecycleState = lifecycleState,
        state = state,
        allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        preorderable = preorderable,
    )
}
