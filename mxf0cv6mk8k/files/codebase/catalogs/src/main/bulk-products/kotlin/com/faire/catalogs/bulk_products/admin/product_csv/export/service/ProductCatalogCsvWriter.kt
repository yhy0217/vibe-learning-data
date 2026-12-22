package com.faire.catalogs.bulk_products.admin.product_csv.export.service

import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.csv.writeNext
import com.faire.proto.data.Product
import com.opencsv.CSVWriter
import java.io.Writer

internal class ProductCatalogCsvWriter(
    outputWriter: Writer,
    priceColumnWriterFactory: PriceColumnWriterFactory,
    productOptionSorter: ProductOptionSorter,
    private val config: CsvWriteConfig,
) {
    private val csvWriter = CSVWriter(outputWriter)
    private val columnWriters = listOf(
        TokenColumnWriter,
        ProductNameColumnWriter,
        SkuColumnWriter,
        ActiveColumnWriter,
        priceColumnWriterFactory.getWholesalePriceColumnWriter(),
        priceColumnWriterFactory.getRetailPriceColumnWriter(),
        HasCadPricesColumnWriter,
        priceColumnWriterFactory.getWholesaleCADPriceColumnWriter(),
        priceColumnWriterFactory.getRetailCADPriceColumnWriter(),
        HasGbpPricesColumnWriter,
        priceColumnWriterFactory.getWholesaleGBPPriceColumnWriter(),
        priceColumnWriterFactory.getRetailGBPPriceColumnWriter(),
        HasEurPricesColumnWriter,
        priceColumnWriterFactory.getWholesaleEurPriceColumnWriter(),
        priceColumnWriterFactory.getRetailEurPriceColumnWriter(),
        CaseSizeColumnWriter,
        MinOrderQuantityColumnWriter,
        AvailableUnitsColumnWriter,
        TariffCodeColumnWriter,
        DescriptionColumnWriter,
        FabricColumnWriter,
        CareInstructionColumnWriter,
        ApparelSeasonColumnWriter,
        PreorderableColumnWriter,
        ExpectedShipDateColumnWriter,
        OrderByDateColumnWriter,
        ImageColumnsWriter(config.numImageColumns),
        ProductTypeColumnWriter,
        LengthColumnWriter,
        WidthColumnWriter,
        HeightColumnWriter,
        WeightColumnWriter,
        Option1NameColumnWriter,
        Option1ValueColumnWriter,
        Option2NameColumnWriter,
        Option2ValueColumnWriter,
        Option3NameColumnWriter,
        Option3ValueColumnWriter,
        BackorderedUntilColumnWriter,
        HasTestersColumnWriter,
        priceColumnWriterFactory.getTesterPriceColumnWriter(),
        MadeInCountryColumnWriter,
        AllowSalesWhenOutOfStockColumnWriter,
    )
    private val productRowWriter = ProductRowWriter(columnWriters, csvWriter, productOptionSorter)

    fun writeHeader() {
        val headerLine = columnWriters.flatMap { getColumnHeaderCells(it) }
        csvWriter.writeNext(headerLine)
    }

    fun writeProducts(products: List<Product>) {
        writeAndFlushProducts(products, productRowWriter)
    }

    private fun getColumnHeaderCells(columnWriter: ColumnWriter): List<String> {
        return listOfRepeatedValue(
            size = columnWriter.numberOfCells,
            value = getHeaderName(columnWriter),
        )
    }

    private fun getHeaderName(columnWriter: ColumnWriter): String {
        return if (config.withHeaderDescriptions) {
            "${columnWriter.columnType.headerName}\n${columnWriter.columnType.headerDescription}"
        } else {
            columnWriter.columnType.headerName
        }
    }

    private fun writeAndFlushProducts(products: List<Product>, productRowWriter: ProductRowWriter) {
        for (product in products) {
            productRowWriter.write(product)
        }
        csvWriter.flush()
    }
}

internal data class CsvWriteConfig(
    val numImageColumns: Int,
    val withHeaderDescriptions: Boolean,
)

private fun listOfRepeatedValue(size: Int, value: String): List<String> {
    return generateSequence { value }.take(size).toList()
}
