package com.faire.catalogs.bulk_products.admin.product_csv.export.service

import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.core.protos.isDefaultOption
import com.faire.csv.writeNext
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.opencsv.CSVWriter

internal class ProductRowWriter constructor(
    private val columnWriters: List<ColumnWriter>,
    private val csvWriter: CSVWriter,
    private val productOptionSorter: ProductOptionSorter,
) {
    fun write(product: Product) {
        val productLine = columnWriters.flatMap { it.writeProductCells(product) }
        csvWriter.writeNext(productLine)
        writeOptions(product, columnWriters)
    }

    private fun writeOptions(
        product: Product,
        columnWriters: List<ColumnWriter>,
    ) {
        // Don't write default options
        if (product.options.size == 1 && product.options.single().isDefaultOption()) {
            return
        }

        for (option in productOptionSorter.sortedOptionsByVariationMapOrder(product)) {
            writeOption(product, option, columnWriters)
        }
    }

    private fun writeOption(
        product: Product,
        option: ProductOption,
        columnWriters: List<ColumnWriter>,
    ) {
        val optionLine = columnWriters.flatMap { it.writeOptionCells(option, product) }
        csvWriter.writeNext(optionLine)
    }
}
