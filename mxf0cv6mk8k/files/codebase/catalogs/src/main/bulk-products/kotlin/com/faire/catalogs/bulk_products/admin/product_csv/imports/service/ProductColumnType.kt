package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.FieldValidity.OPTION_ONLY
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.FieldValidity.PRODUCT_AND_OPTION
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.FieldValidity.PRODUCT_ONLY
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.FieldValidity.PRODUCT_SHORTHAND_OR_OPTION
import com.faire.csv.columns.Cardinality
import com.faire.csv.columns.Cardinality.MULTIPLE
import com.faire.csv.columns.Cardinality.ONE
import com.faire.csv.columns.ColumnType

internal enum class ProductColumnType constructor(
    override val headerName: String,
    override val headerDescription: String,
    override val cardinality: Cardinality,
    private val fieldValidity: FieldValidity,
) : ColumnType {
    TOKEN(
        headerName = "Token",
        headerDescription = "\nDo not change",
        cardinality = ONE,
        fieldValidity = PRODUCT_AND_OPTION,
    ),
    NAME(
        headerName = "Product Name",
        headerDescription = "\nMandatory",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    ACTIVE(
        headerName = "Active",
        headerDescription = "True/False\nMandatory",
        cardinality = ONE,
        fieldValidity = PRODUCT_AND_OPTION,
    ),
    DESCRIPTION(
        headerName = "Description",
        headerDescription = "1000 characters maximum; please be descriptive!\nMandatory",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    PREORDERABLE(
        headerName = "Available for Pre-Order",
        headerDescription = "True/False\nMandatory",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    EXPECTED_SHIP_DATE(
        headerName = "Ship By Date",
        headerDescription = "For preorders only\nMandatory for preorder",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    ORDER_BY_DATE(
        headerName = "Order By Date",
        headerDescription = "For preorders only\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    WHOLESALE_PRICE(
        headerName = "Wholesale Price",
        headerDescription = "Per unit\nMandatory",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    RETAIL_PRICE(
        headerName = "Retail Price",
        headerDescription = "Per unit\nMandatory",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    CAN_WHOLESALE_PRICE_CAD(
        headerName = "Canada Wholesale Price (CAD)",
        headerDescription = "Per unit\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    CAN_RETAIL_PRICE_CAD(
        headerName = "Canada Retail Price (CAD)",
        headerDescription = "Per unit\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    GBR_WHOLESALE_PRICE_GBP(
        headerName = "United Kingdom Wholesale Price (GBP)",
        headerDescription = "Per unit\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    GBR_RETAIL_PRICE_GBP(
        headerName = "United Kingdom Retail Price (GBP)",
        headerDescription = "Per unit\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    EU_WHOLESALE_PRICE_EUR(
        headerName = "EU Wholesale Price (EUR)",
        headerDescription = "Per unit\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    EU_RETAIL_PRICE_EUR(
        headerName = "EU Retail Price (EUR)",
        headerDescription = "Per unit\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    CASE_SIZE(
        headerName = "Case Size",
        headerDescription = "Minimum increment of units for a given option and size\n" +
            "Mandatory of selling individual units",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    PRODUCT_POSITION(
        headerName = "Product Position",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    OPTION_1_NAME(
        headerName = "Option 1 Name",
        headerDescription = "(Color, Scent, Material, Size)\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    OPTION_1_VALUE(
        headerName = "Option 1 Value",
        headerDescription = "(Blue, Vanilla, Gold, XL)\nOptional",
        cardinality = ONE,
        fieldValidity = OPTION_ONLY,
    ),
    OPTION_2_NAME(
        headerName = "Option 2 Name",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    OPTION_2_VALUE(
        headerName = "Option 2 Value",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = OPTION_ONLY,
    ),
    OPTION_3_NAME(
        headerName = "Option 3 Name",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    OPTION_3_VALUE(
        headerName = "Option 3 Value",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = OPTION_ONLY,
    ),
    IMAGE(
        headerName = "Image",
        headerDescription = "\nOptional",
        cardinality = MULTIPLE,
        fieldValidity = PRODUCT_AND_OPTION,
    ),
    PRODUCT_TYPE(
        headerName = "Product Type",
        headerDescription = "\nMandatory",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    SKU(
        headerName = "SKU",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    TARIFF_CODE(
        headerName = "Tariff Code",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    LENGTH(
        headerName = "Length",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    WIDTH(
        headerName = "Width",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    HEIGHT(
        headerName = "Height",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    WEIGHT(
        headerName = "Weight",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    BACKORDERED_UNTIL(
        headerName = "Backordered Until",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_AND_OPTION,
    ),
    MINIMUM_ORDER_QUANTITY(
        headerName = "Minimum Order Quantity",
        headerDescription = "Minimum number of units for a given option and size\nMandatory if selling individual units",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    AVAILABLE_UNITS(
        headerName = "Available Units",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    HAS_TESTERS(
        headerName = "Has Testers",
        headerDescription = "True/False\nMandatory",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    TESTER_PRICE(
        headerName = "Tester Price",
        headerDescription = "\nMandatory if has testers",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    FABRIC_CONTENT(
        headerName = "Fabric Content",
        headerDescription = "\nMandatory for apparel only",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    CARE_INSTRUCTIONS(
        headerName = "Care Instructions",
        headerDescription = "\nMandatory for apparel only",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    APPAREL_SEASON(
        headerName = "Season",
        headerDescription = "\nMandatory for apparel only",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    MADE_IN_COUNTRY(
        headerName = "Made in Country",
        headerDescription = "\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    ALLOW_SALES_WHEN_OUT_OF_STOCK(
        headerName = "Allow Sales When Out of Stock",
        headerDescription = "True/False\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_ONLY,
    ),
    HAS_CAD_PRICES(
        headerName = "Has CAD Prices",
        headerDescription = "True/False\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    HAS_GBP_PRICES(
        headerName = "Has GBP Prices",
        headerDescription = "True/False\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    HAS_EUR_PRICES(
        headerName = "Has EUR Prices",
        headerDescription = "True/False\nOptional",
        cardinality = ONE,
        fieldValidity = PRODUCT_SHORTHAND_OR_OPTION,
    ),
    ;

    fun isShorthandColumn(): Boolean {
        return fieldValidity == PRODUCT_SHORTHAND_OR_OPTION
    }
}
