package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.csv.rows.IParsedRow

internal class ProductRowGroup constructor(
    rows: List<IParsedRow<ProductRowParseData>>,
) {
    val productRow = rows.first()
    val optionRows = rows.subList(1, rows.size)
}
