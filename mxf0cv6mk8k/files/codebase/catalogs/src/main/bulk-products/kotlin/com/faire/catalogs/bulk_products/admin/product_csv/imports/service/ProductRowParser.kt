@file:TagProductArea(ProductArea.CSV_IMPORT)

package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.Errors
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnMapping
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.ACTIVE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.ALLOW_SALES_WHEN_OUT_OF_STOCK
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.APPAREL_SEASON
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.AVAILABLE_UNITS
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.BACKORDERED_UNTIL
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.CAN_RETAIL_PRICE_CAD
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.CAN_WHOLESALE_PRICE_CAD
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.CARE_INSTRUCTIONS
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.CASE_SIZE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.DESCRIPTION
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.EU_RETAIL_PRICE_EUR
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.EU_WHOLESALE_PRICE_EUR
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.EXPECTED_SHIP_DATE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.FABRIC_CONTENT
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.GBR_RETAIL_PRICE_GBP
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.GBR_WHOLESALE_PRICE_GBP
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.HAS_CAD_PRICES
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.HAS_EUR_PRICES
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.HAS_GBP_PRICES
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.HAS_TESTERS
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.HEIGHT
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.IMAGE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.LENGTH
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.NAME
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.OPTION_1_NAME
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.OPTION_2_NAME
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.OPTION_3_NAME
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.PREORDERABLE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.PRODUCT_POSITION
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.RETAIL_PRICE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.SKU
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.TARIFF_CODE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.TESTER_PRICE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.TOKEN
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.WEIGHT
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.WHOLESALE_PRICE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType.WIDTH
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParseData
import com.faire.common.trimToNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.csv.columns.Column
import com.faire.csv.columns.ColumnType
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.Row
import com.faire.csv.rows.RowParser
import com.faire.proto.data.ProductCsvError

internal class ProductRowParser(
    private val mapping: ProductColumnMapping,
) : RowParser<ProductRowParseData, List<ProductCsvError>> {
    override fun parseRow(row: Row): CsvResult<ParsedRow<ProductRowParseData>, List<ProductCsvError>> {
        val errors = mutableListOf<ProductCsvError>()
        val data = ProductRowParseData(
            token = parseFieldFromRow(row, TOKEN, ::parseStringCell, errors),
            name = parseFieldFromRow(row, NAME, ::parseStringCell, errors),
            active = parseFieldFromRow(row, ACTIVE, ::parseBooleanCell, errors),
            description = parseFieldFromRow(row, DESCRIPTION, ::parseStringCell, errors),
            preorderable = parseFieldFromRow(row, PREORDERABLE, ::parseBooleanCell, errors),
            expectedShipDate = parseFieldFromRow(row, EXPECTED_SHIP_DATE, ::parseDateTimeCell, errors),
            orderByDate = parseFieldFromRow(row, ORDER_BY_DATE, ::parseDateTimeCell, errors),
            hasCADPrices = parseFieldFromRow(row, HAS_CAD_PRICES, ::parseBooleanCell, errors),
            wholesalePriceCents = parseFieldFromRow(row, WHOLESALE_PRICE, ::parseMoneyCell, errors),
            retailPriceCents = parseFieldFromRow(row, RETAIL_PRICE, ::parseMoneyCell, errors),
            canWholesalePriceCentsCad = parseFieldFromRow(row, CAN_WHOLESALE_PRICE_CAD, ::parseMoneyCell, errors),
            canRetailPriceCentsCad = parseFieldFromRow(row, CAN_RETAIL_PRICE_CAD, ::parseMoneyCell, errors),
            hasGBPPrices = parseFieldFromRow(row, HAS_GBP_PRICES, ::parseBooleanCell, errors),
            gbrRetailPriceCentsGbp = parseFieldFromRow(row, GBR_RETAIL_PRICE_GBP, ::parseMoneyCell, errors),
            gbrWholesalePriceCentsGbp = parseFieldFromRow(row, GBR_WHOLESALE_PRICE_GBP, ::parseMoneyCell, errors),
            hasEURPrices = parseFieldFromRow(row, HAS_EUR_PRICES, ::parseBooleanCell, errors),
            euRetailPriceCentsEur = parseFieldFromRow(row, EU_RETAIL_PRICE_EUR, ::parseMoneyCell, errors),
            euWholesalePriceCentsEur = parseFieldFromRow(row, EU_WHOLESALE_PRICE_EUR, ::parseMoneyCell, errors),
            unitMultiplier = parseFieldFromRow(row, CASE_SIZE, ::parseIntegerCell, errors),
            makerRelativePosition = parseFieldFromRow(row, PRODUCT_POSITION, ::parseIntegerCell, errors),
            option1Name = parseFieldFromRow(row, OPTION_1_NAME, ::parseStringCell, errors),
            option1Value = parseFieldFromRow(row, OPTION_1_VALUE, ::parseStringCell, errors),
            option2Name = parseFieldFromRow(row, OPTION_2_NAME, ::parseStringCell, errors),
            option2Value = parseFieldFromRow(row, OPTION_2_VALUE, ::parseStringCell, errors),
            option3Name = parseFieldFromRow(row, OPTION_3_NAME, ::parseStringCell, errors),
            option3Value = parseFieldFromRow(row, OPTION_3_VALUE, ::parseStringCell, errors),
            images = parseMultiFieldFromRow(row, IMAGE, ::parseHttpUrlCell, errors),
            productType = parseFieldFromRow(row, PRODUCT_TYPE, ::parseStringCell, errors),
            brandCode = parseFieldFromRow(row, SKU, ::parseStringCell, errors),
            tariffCode = parseFieldFromRow(row, TARIFF_CODE, ::parseStringCell, errors),
            length = parseFieldFromRow(row, LENGTH, ::parseDecimalCell, errors),
            width = parseFieldFromRow(row, WIDTH, ::parseDecimalCell, errors),
            height = parseFieldFromRow(row, HEIGHT, ::parseDecimalCell, errors),
            weight = parseFieldFromRow(row, WEIGHT, ::parseDecimalCell, errors),
            backorderedUntil = parseFieldFromRow(row, BACKORDERED_UNTIL, ::parseDateTimeCell, errors),
            minOrderQuantity = parseFieldFromRow(row, MINIMUM_ORDER_QUANTITY, ::parseIntegerCell, errors),
            availableUnits = parseFieldFromRow(row, AVAILABLE_UNITS, ::parseIntegerCell, errors),
            hasTesters = parseFieldFromRow(row, HAS_TESTERS, ::parseBooleanCell, errors),
            testerPriceCents = parseFieldFromRow(row, TESTER_PRICE, ::parseMoneyCell, errors),
            fabricContent = parseFieldFromRow(row, FABRIC_CONTENT, ::parseStringCell, errors),
            careInstructions = parseFieldFromRow(row, CARE_INSTRUCTIONS, ::parseCareInstructionsCell, errors),
            apparelSeason = parseFieldFromRow(row, APPAREL_SEASON, ::parseApparelSeasonCell, errors),
            madeInCountry = parseFieldFromRow(row, MADE_IN_COUNTRY, ::parseCountryCell, errors),
            allowSalesWhenOutOfStock = parseFieldFromRow(row, ALLOW_SALES_WHEN_OUT_OF_STOCK, ::parseBooleanCell, errors),
        )
        return if (errors.isEmpty()) {
            CsvResult.Success(ParsedRow(row, data))
        } else {
            CsvResult.Failure(errors.toList())
        }
    }

    private fun <T> parseFieldFromRow(
        row: Row,
        type: ColumnType,
        cellParser: (String) -> CsvResult<T, String>,
        errors: MutableList<ProductCsvError>,
    ): T? {
        val column = mapping.getSingleColumn(type)
            ?: return null
        return parseCellFromColumn(row, column, cellParser, errors)
    }

    private fun <T> parseCellFromColumn(
        row: Row,
        column: Column,
        cellParser: (String) -> CsvResult<T, String>,
        errors: MutableList<ProductCsvError>,
    ): T? {
        val cell = row.getCell(column)?.trimToNull() ?: return null
        return when (val result = cellParser(cell)) {
            is CsvResult.Success<T, String> -> result.value
            is CsvResult.Failure<T, String> -> {
                errors.add(
                    Errors.cellFormatError(
                        row,
                        column,
                        cell,
                        result.error,
                    ),
                )
                null
            }
        }
    }

    private fun <T> parseMultiFieldFromRow(
        row: Row,
        type: ColumnType,
        cellParser: (String) -> CsvResult<T, String>,
        errors: MutableList<ProductCsvError>,
    ): List<T?> {
        val columns = mapping.getMultiColumn(type)
        val result = mutableListOf<T?>()
        for (column in columns) {
            val value = parseCellFromColumn(row, column, cellParser, errors)
            result.add(value)
        }
        return result.toList()
    }
}
