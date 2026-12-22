package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.catalogs.bulk_products.service.AllProductExport
import com.faire.catalogs.bulk_products.service.BulkProductExportRequestResolver
import com.faire.catalogs.bulk_products.service.DefaultProductExport
import com.faire.catalogs.bulk_products.service.FilteredProductExport
import com.faire.catalogs.bulk_products.service.SpecifiedProductsExport
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductExportRequest.ExportType
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductFilter.Type
import com.faire.proto.product.BrandProductsFilterRequest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductExportRequestResolverTest {
    private val productTokens: List<Token<PRODUCT>> = listOf(Token.generate(), Token.generate())

    private val validProductFilters = BrandProductsFilterRequest(
        brandProductFilters = listOf(
            BrandProductFilter(
                productViewColumn = ProductViewColumn.PRODUCT_NAME,
                type = Type.STRING,
                comparator = Comparator.EQUAL_TO,
                stringValue = "Gucci Dress",
            ),
        ),
    )

    private val invalidProductFilters = BrandProductsFilterRequest(
        brandProductFilters = listOf(
            BrandProductFilter(
                productViewColumn = null,
                type = Type.NUMBER,
                comparator = Comparator.EQUAL_TO,
                intValue = 1,
            ),
        ),
    )

    @Test
    fun `resolves DEFAULT_BULK_EXPORT_PRODUCTS to DefaultProductExport`() {
        val result = BulkProductExportRequestResolver.resolve(
            exportType = ExportType.DEFAULT_BULK_EXPORT_PRODUCTS,
            productTokens = productTokens,
            productFilters = null,
        )

        assertThat(result).isEqualTo(DefaultProductExport)
    }

    @Test
    fun `resolves ALL_PRODUCTS to AllProductExport`() {
        val result = BulkProductExportRequestResolver.resolve(
            exportType = ExportType.ALL_PRODUCTS,
            productTokens = productTokens,
            productFilters = null,
        )

        assertThat(result).isEqualTo(AllProductExport)
    }

    @Test
    fun `resolves SELECTED_PRODUCTS to SpecifiedProductsExport with the given tokens`() {
        val result = BulkProductExportRequestResolver.resolve(
            exportType = ExportType.SELECTED_PRODUCTS,
            productTokens = productTokens,
            productFilters = null,
        ) as SpecifiedProductsExport

        assertThat(result.productTokens).isEqualTo(productTokens)
    }

    @Test
    fun `resolves FILTERED_PRODUCTS to FilteredProductExport when the filters are valid`() {
        val result = BulkProductExportRequestResolver.resolve(
            exportType = ExportType.FILTERED_PRODUCTS,
            productTokens = listOf(),
            productFilters = validProductFilters,
        ) as FilteredProductExport

        assertThat(result.productFilters).isEqualTo(validProductFilters)
    }

    @Test
    fun `FILTERED_PRODUCTS throws badRequest when no filters are provided`() {
        assertThatThrownBy {
            BulkProductExportRequestResolver.resolve(
                exportType = ExportType.FILTERED_PRODUCTS,
                productTokens = listOf(),
                productFilters = null,
            )
        }.isBadRequest("No filter provided")
    }

    @Test
    fun `FILTERED_PRODUCTS throws badRequest with the validation failure message when the filters are invalid`() {
        assertThatThrownBy {
            BulkProductExportRequestResolver.resolve(
                exportType = ExportType.FILTERED_PRODUCTS,
                productTokens = listOf(),
                productFilters = invalidProductFilters,
            )
        }.isBadRequest("Invalid productViewColumn")
    }

    @Test
    fun `falls back to SpecifiedProductsExport for an unrecognized exportType when productTokens are given`() {
        val result = BulkProductExportRequestResolver.resolve(
            exportType = ExportType.EXPORT_TYPE_UNKNOWN,
            productTokens = productTokens,
            productFilters = null,
        ) as SpecifiedProductsExport

        assertThat(result.productTokens).isEqualTo(productTokens)
    }

    @Test
    fun `falls back to DefaultProductExport for an unrecognized exportType when no productTokens are given`() {
        val result = BulkProductExportRequestResolver.resolve(
            exportType = ExportType.EXPORT_TYPE_UNKNOWN,
            productTokens = listOf(),
            productFilters = null,
        )

        assertThat(result).isEqualTo(DefaultProductExport)
    }

    @Test
    fun `falls back to SpecifiedProductsExport for a null exportType when productTokens are given`() {
        val result = BulkProductExportRequestResolver.resolve(
            exportType = null,
            productTokens = productTokens,
            productFilters = null,
        ) as SpecifiedProductsExport

        assertThat(result.productTokens).isEqualTo(productTokens)
    }
}
