package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.service.BrandProductCriteriaProvider
import com.faire.catalogs.products.service.InventoryCountSource
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MATCHING_NAME = "Blue Ceramic Mug"
private const val OTHER_NAME = "Linen Napkin"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandProductCriteriaProviderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `no filters returns every product of the brand and none of another brand`() {
        val owned = seedProduct(brand, Product.LifecycleState.PUBLISHED)
        val draft = seedProduct(brand, Product.LifecycleState.DRAFT)
        val foreign = seedProduct(brandBuilderProvider.get().build(), Product.LifecycleState.PUBLISHED)

        val matched = matchingProductTokens(productFilters = null)

        assertThat(matched).containsExactlyInAnyOrder(owned, draft)
        assertThat(matched).doesNotContain(foreign)
    }

    @Test
    fun `an empty filter request matches the same products as no filters`() {
        seedProduct(brand, Product.LifecycleState.PUBLISHED)
        seedProduct(brand, Product.LifecycleState.DRAFT)

        assertThat(matchingProductTokens(BrandProductsFilterRequest()))
            .containsExactlyInAnyOrderElementsOf(matchingProductTokens(productFilters = null))
    }

    @Test
    fun `the state filter is applied`() {
        val published = seedProduct(brand, Product.LifecycleState.PUBLISHED)
        seedProduct(brand, Product.LifecycleState.DRAFT)

        assertThat(matchingProductTokens(BrandProductsFilterRequest(state = StateCategory.PUBLISHED)))
            .containsExactly(published)
    }

    @Test
    fun `the query filter is trimmed and applied`() {
        val matching = seedProduct(brand, Product.LifecycleState.PUBLISHED, name = MATCHING_NAME)
        seedProduct(brand, Product.LifecycleState.PUBLISHED, name = OTHER_NAME)

        assertThat(matchingProductTokens(BrandProductsFilterRequest(query = "  Ceramic  ")))
            .containsExactly(matching)
    }

    @Test
    fun `a brand with no products matches nothing`() {
        assertThat(matchingProductTokens(productFilters = null)).isEmpty()
    }

    private fun seedProduct(
        forBrand: BrandEvent,
        lifecycleState: Product.LifecycleState,
        name: String? = null,
    ): Token<PRODUCT> {
        val builder = productBuilderProvider.get().setLifecycleState(lifecycleState)
        if (name != null) builder.setName(name)
        return builder.build(forBrand).token!!.toToken()
    }

    private fun matchingProductTokens(productFilters: BrandProductsFilterRequest?): List<Token<PRODUCT>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductCriteriaProvider.brandProductCriteria(
                session = session,
                brandToken = brand.token,
                productFilters = productFilters,
                inventoryCountSource = InventoryCountSource.OptionLevel,
            ).list().map { it.token }.distinct()
        }
    }
}
