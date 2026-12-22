package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.csv.CsvResult
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCsvError
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class DuplicateNamedActiveProductsValidator @Inject constructor(
    private val transactor: Transactor,
) {
    fun validate(group: ProductRowGroup, brandToken: Token<BRAND>): CsvResult<Unit, List<ProductCsvError>> {
        return if (wouldCreateDuplicateActiveNamedProducts(group, brandToken)) {
            val productName = group.productRow.data.name
            CsvResult.Failure(listOf(Errors.duplicateProductError(group.productRow, productName = productName.orEmpty())))
        } else {
            CsvResult.Success(Unit)
        }
    }

    private fun wouldCreateDuplicateActiveNamedProducts(
        group: ProductRowGroup,
        brandToken: Token<BRAND>,
    ): Boolean {
        val productRow = group.productRow
        val name = productRow.data.name

        return productRow.data.token == null && productRow.data.active == true
            && activeProductExistsInDb(name, brandToken)
    }

    private fun activeProductExistsInDb(name: String?, brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ProductQueries.anyForSaleProductsWithName(session, brandToken, name)
        }
    }
}
