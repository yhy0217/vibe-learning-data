package com.faire.catalogs.false_oos.events

import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.false_oos.events.RestockEventListener.OptionStateRow
import com.faire.catalogs.false_oos.persistence.queries.BrandProductOptionExclusionKey
import com.faire.catalogs.false_oos.service.FalseOosExclusionService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RestockEventListenerTest {
    private val readSession = mockk<ReadSession>(relaxed = true)
    private val transactor = mockk<Transactor>()
    private val falseOosExclusionService = FakeFalseOosExclusionService()
    private var optionRows: List<OptionStateRow> = listOf()

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken1 = Token.generate<PRODUCT_OPTION>()
    private val productOptionToken2 = Token.generate<PRODUCT_OPTION>()

    private lateinit var listener: RestockEventListener

    @BeforeEach
    fun setUp() {
        // The listener's callPrimary block returns the projected rows; bypass Yawn by returning
        // whatever the current test configured directly.
        every { transactor.callPrimaryReadOnly<Any?>(any(), any()) } answers {
            @Suppress("UNCHECKED_CAST")
            optionRows as Any?
        }

        listener = RestockEventListener(
            transactor = transactor,
            falseOosExclusionService = falseOosExclusionService.instance,
        )
    }

    @Test
    fun `option-level event deletes the exclusion when the option is for sale and published`() {
        optionRows = listOf(
            row(
                productToken,
                productOptionToken1,
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ),
        )

        listener.consumeBatch(
            listOf(BackInStockNotificationEvent(productToken = productToken, productOptionToken = productOptionToken1, brandToken = brandToken)),
        )

        assertThat(falseOosExclusionService.deleteCalls.single().toSet()).isEqualTo(
            setOf(BrandProductOptionExclusionKey(brandToken, productOptionToken1)),
        )
    }

    @Test
    fun `option-level event skips deletion when state is not FOR_SALE`() {
        optionRows = listOf(
            row(
                productToken,
                productOptionToken1,
                state = Product.State.NOT_FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ),
        )

        listener.consumeBatch(
            listOf(BackInStockNotificationEvent(productToken = productToken, productOptionToken = productOptionToken1, brandToken = brandToken)),
        )

        assertThat(falseOosExclusionService.deleteCalls).isEmpty()
    }

    @Test
    fun `option-level event skips deletion when lifecycleState is not PUBLISHED`() {
        optionRows = listOf(
            row(
                productToken,
                productOptionToken1,
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
            ),
        )

        listener.consumeBatch(
            listOf(BackInStockNotificationEvent(productToken = productToken, productOptionToken = productOptionToken1, brandToken = brandToken)),
        )

        assertThat(falseOosExclusionService.deleteCalls).isEmpty()
    }

    @Test
    fun `product-level event deletes exclusions only for for-sale and published options`() {
        optionRows = listOf(
            row(
                productToken,
                productOptionToken1,
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ),
            row(
                productToken,
                productOptionToken2,
                state = Product.State.NOT_FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ),
        )

        listener.consumeBatch(
            listOf(BackInStockNotificationEvent(productToken = productToken, productOptionToken = null, brandToken = brandToken)),
        )

        assertThat(falseOosExclusionService.deleteCalls.single().toSet()).isEqualTo(
            setOf(BrandProductOptionExclusionKey(brandToken, productOptionToken1)),
        )
    }

    @Test
    fun `product-level event with no matching options does not call the service`() {
        optionRows = listOf()

        listener.consumeBatch(
            listOf(BackInStockNotificationEvent(productToken = productToken, productOptionToken = null, brandToken = brandToken)),
        )

        assertThat(falseOosExclusionService.deleteCalls).isEmpty()
    }

    @Test
    fun `mixed batch merges option-level and product-level keys`() {
        val product2 = Token.generate<PRODUCT>()
        val product2Option = Token.generate<PRODUCT_OPTION>()
        val brand2 = Token.generate<BRAND>()
        optionRows = listOf(
            row(
                productToken,
                productOptionToken1,
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ),
            row(
                product2,
                product2Option,
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
            ),
        )

        listener.consumeBatch(
            listOf(
                BackInStockNotificationEvent(productToken = productToken, productOptionToken = productOptionToken1, brandToken = brandToken),
                BackInStockNotificationEvent(productToken = product2, productOptionToken = null, brandToken = brand2),
            ),
        )

        assertThat(falseOosExclusionService.deleteCalls.single().toSet()).isEqualTo(
            setOf(
                BrandProductOptionExclusionKey(brandToken, productOptionToken1),
                BrandProductOptionExclusionKey(brand2, product2Option),
            ),
        )
    }

    @Test
    fun `empty batch is a no-op`() {
        listener.consumeBatch(listOf())

        assertThat(falseOosExclusionService.deleteCalls).isEmpty()
    }

    private fun row(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        state: Product.State,
        lifecycleState: Product.LifecycleState,
    ): OptionStateRow = OptionStateRow(productToken, optionToken, state, lifecycleState)

    /**
     * Records the [BrandProductOptionExclusionKey] collections passed to `deleteExclusions(...)`.
     */
    private class FakeFalseOosExclusionService {
        val instance: FalseOosExclusionService = mockk(relaxed = true)
        val deleteCalls: MutableList<Collection<BrandProductOptionExclusionKey>> = mutableListOf()

        init {
            every { instance.deleteExclusions(any()) } answers {
                val keys = firstArg<Collection<BrandProductOptionExclusionKey>>()
                deleteCalls += keys
                keys.size
            }
        }
    }
}
