package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.persistence.queries.BrandCatalogExportQueries.DISCONTINUED_PRODUCTS_STALENESS_PERIOD
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.bulk_products.service.StalePreorderOptionExportResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductFilter.Type
import com.faire.proto.product.BrandProductsFilterRequest
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class StalePreorderOptionExportResolverTest {
    private val now = DateTime.parse("2026-11-10T12:00:00Z")
    private val shipWindowDays = 31L
    private val stalePreorderShipDate = now.minusDays(shipWindowDays.toInt() + DISCONTINUED_PRODUCTS_STALENESS_PERIOD + 1)
    private val freshPreorderShipDate = now.minusDays(shipWindowDays.toInt() + DISCONTINUED_PRODUCTS_STALENESS_PERIOD - 1)

    @Test
    fun `keeps stale options when the export is filtered to preorder products`() {
        val filters = exportFilters(
            productFilters = BrandProductsFilterRequest(brandProductFilters = listOf(preorderableFilter(true))),
        )

        assertThat(StalePreorderOptionExportResolver.keepsStaleOptions(filters)).isTrue()
    }

    @Test
    fun `keeps stale options when the export selects products`() {
        val filters = exportFilters(productTokens = listOf("p_selected".toToken<PRODUCT>()))

        assertThat(StalePreorderOptionExportResolver.keepsStaleOptions(filters)).isTrue()
    }

    @Test
    fun `keeps stale options when the export selects options`() {
        val filters = exportFilters(
            productOptionTokensByProductToken = mapOf(
                "p_selected".toToken<PRODUCT>() to setOf("po_selected".toToken<PRODUCT_OPTION>()),
            ),
        )

        assertThat(StalePreorderOptionExportResolver.keepsStaleOptions(filters)).isTrue()
    }

    @Test
    fun `drops stale options for an unfiltered export`() {
        assertThat(StalePreorderOptionExportResolver.keepsStaleOptions(exportFilters())).isFalse()
    }

    @Test
    fun `drops stale options when the export filters to non-preorder products or on other columns`() {
        val filters = exportFilters(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    preorderableFilter(false),
                    BrandProductFilter(
                        productViewColumn = ProductViewColumn.PRODUCT_NAME,
                        type = Type.STRING,
                        comparator = Comparator.CONTAINS,
                        stringValue = "Jar",
                    ),
                ),
            ),
            productTokens = listOf(),
        )

        assertThat(StalePreorderOptionExportResolver.keepsStaleOptions(filters)).isFalse()
    }

    @Test
    fun `exports options that are not preorders or whose ship window is still recent`() {
        val product = Product(lifecycleState = UNPUBLISHED)

        assertThat(shouldExport(product, ProductOption(lifecycleState = UNPUBLISHED), keepsStaleOptions = false))
            .isTrue()
        assertThat(shouldExport(product, preorderOption(UNPUBLISHED, freshPreorderShipDate), keepsStaleOptions = false))
            .isTrue()
    }

    @Test
    fun `drops a stale preorder option when the export does not keep stale options`() {
        val option = preorderOption(UNPUBLISHED, stalePreorderShipDate)

        assertThat(shouldExport(Product(lifecycleState = UNPUBLISHED), option, keepsStaleOptions = false)).isFalse()
    }

    @Test
    fun `exports a stale preorder option of an unpublished product when the export keeps stale options`() {
        val option = preorderOption(PUBLISHED, stalePreorderShipDate)

        assertThat(shouldExport(Product(lifecycleState = UNPUBLISHED), option, keepsStaleOptions = true)).isTrue()
    }

    @Test
    fun `exports a stale unpublished preorder option of a published product when the export keeps stale options`() {
        val option = preorderOption(UNPUBLISHED, stalePreorderShipDate)

        assertThat(shouldExport(Product(lifecycleState = PUBLISHED), option, keepsStaleOptions = true)).isTrue()
    }

    @Test
    fun `drops a stale preorder option when both the product and option are published`() {
        val option = preorderOption(PUBLISHED, stalePreorderShipDate)

        assertThat(shouldExport(Product(lifecycleState = PUBLISHED), option, keepsStaleOptions = true)).isFalse()
    }

    private fun shouldExport(product: Product, option: ProductOption, keepsStaleOptions: Boolean): Boolean =
        StalePreorderOptionExportResolver.shouldExport(
            product = product,
            option = option,
            keepsStaleOptions = keepsStaleOptions,
            now = now,
        )

    private fun preorderOption(lifecycleState: Product.LifecycleState, shipDate: DateTime): ProductOption = ProductOption(
        lifecycleState = lifecycleState,
        orderabilityType = ProductOption.OrderabilityType.PREORDER,
        expectedShipDate = shipDate.millis,
        expectedShipWindowDays = shipWindowDays,
    )

    private fun preorderableFilter(value: Boolean): BrandProductFilter = BrandProductFilter(
        productViewColumn = ProductViewColumn.PREORDERABLE,
        type = Type.BOOLEAN,
        comparator = Comparator.EQUAL_TO,
        booleanValue = value,
    )

    private fun exportFilters(
        productTokens: List<Token<PRODUCT>>? = null,
        productFilters: BrandProductsFilterRequest? = null,
        productOptionTokensByProductToken: Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>>? = null,
    ): ExportProductFilters = ExportProductFilters(
        brandToken = "b_brand".toToken<BRAND>(),
        currentTimeInMillis = now.millis,
        productTokens = productTokens,
        productFilters = productFilters,
        productOptionTokensByProductToken = productOptionTokensByProductToken,
    )
}
