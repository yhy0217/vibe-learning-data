package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.RowClassification

internal class ProductRowClassification(
    productRow: ParsedRow<ProductRowParseData>,
) : RowClassification<ProductRowParseData>(productRow)

internal class ProductOptionRowClassification(
    productRow: ParsedRow<ProductRowParseData>,
) : RowClassification<ProductRowParseData>(productRow)
