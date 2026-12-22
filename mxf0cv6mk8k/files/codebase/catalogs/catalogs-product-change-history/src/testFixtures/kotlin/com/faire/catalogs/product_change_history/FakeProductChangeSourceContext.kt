package com.faire.catalogs.product_change_history

import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.common.test.ResettableFake
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fake implementation of [ProductChangeSourceContext] for testing purposes.
 *
 * This implementation tracks all calls to [set], [get], and [clear] in [changeSourcesSet]
 * to allow tests to verify the proper sequencing of change source context operations.
 *
 * Example usage in tests:
 * ```
 * @MiskTestModule
 * val module = Modules.override(TestCatalogsAppModule).with(FakeProductChangeSourceContextModule)
 *
 * @Inject
 * private lateinit var productChangeSourceContext: FakeProductChangeSourceContext
 *
 * @Test
 * fun `test tracks change source`() {
 *     someOperation(changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE)
 *
 *     assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
 *         ProductCreationSource.SHOP_INTEGRATION_SOURCE,
 *         null, // cleaned after execution
 *     )
 * }
 * ```
 */
@Singleton
class FakeProductChangeSourceContext @Inject constructor() : ProductChangeSourceContext, ResettableFake {
    val changeSourcesSet = mutableListOf<ProductCreationSource?>()

    override fun get(): ProductCreationSource? {
        return changeSourcesSet.lastOrNull()
    }

    override fun set(changeSource: ProductCreationSource?) {
        if (changeSource == get()) {
            return
        }

        changeSourcesSet.add(changeSource)
    }

    override fun clear() {
        changeSourcesSet.add(null)
    }

    override fun reset() {
        changeSourcesSet.clear()
    }
}
