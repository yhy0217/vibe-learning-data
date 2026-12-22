package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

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
import okhttp3.HttpUrl
import org.joda.time.DateTime

internal data class ProductRowParseData(
    val token: String? = null,
    val name: String? = null,
    val active: Boolean? = null,
    val description: String? = null,
    val preorderable: Boolean? = null,
    val expectedShipDate: DateTime? = null,
    val orderByDate: DateTime? = null,
    val wholesalePriceCents: Long? = null,
    val retailPriceCents: Long? = null,
    val hasCADPrices: Boolean? = null,
    val canWholesalePriceCentsCad: Long? = null,
    val canRetailPriceCentsCad: Long? = null,
    val hasGBPPrices: Boolean? = null,
    val gbrWholesalePriceCentsGbp: Long? = null,
    val gbrRetailPriceCentsGbp: Long? = null,
    val hasEURPrices: Boolean? = null,
    val euWholesalePriceCentsEur: Long? = null,
    val euRetailPriceCentsEur: Long? = null,
    val unitMultiplier: Long? = null,
    val availableUnits: Long? = null,
    val makerRelativePosition: Long? = null,
    val option1Name: String? = null,
    val option1Value: String? = null,
    val option2Name: String? = null,
    val option2Value: String? = null,
    val option3Name: String? = null,
    val option3Value: String? = null,
    val images: List<HttpUrl?> = listOf(),
    val productType: String? = null,
    val brandCode: String? = null,
    val tariffCode: String? = null,
    val length: Double? = null,
    val width: Double? = null,
    val height: Double? = null,
    val weight: Double? = null,
    val backorderedUntil: DateTime? = null,
    val minOrderQuantity: Long? = null,
    val hasTesters: Boolean? = null,
    val testerPriceCents: Long? = null,
    val fabricContent: String? = null,
    val careInstructions: String? = null,
    val apparelSeason: String? = null,
    val madeInCountry: String? = null,
    val allowSalesWhenOutOfStock: Boolean? = null,
) {
    fun getColumnValue(type: ProductColumnType): Any? {
        return when (type) {
            TOKEN -> token
            NAME -> name
            ACTIVE -> active
            DESCRIPTION -> description
            PREORDERABLE -> preorderable
            EXPECTED_SHIP_DATE -> expectedShipDate
            ORDER_BY_DATE -> orderByDate
            WHOLESALE_PRICE -> wholesalePriceCents
            RETAIL_PRICE -> retailPriceCents
            CAN_WHOLESALE_PRICE_CAD -> canWholesalePriceCentsCad
            CAN_RETAIL_PRICE_CAD -> canRetailPriceCentsCad
            GBR_WHOLESALE_PRICE_GBP -> gbrWholesalePriceCentsGbp
            GBR_RETAIL_PRICE_GBP -> gbrRetailPriceCentsGbp
            EU_WHOLESALE_PRICE_EUR -> euWholesalePriceCentsEur
            EU_RETAIL_PRICE_EUR -> euRetailPriceCentsEur
            CASE_SIZE -> unitMultiplier
            AVAILABLE_UNITS -> availableUnits
            PRODUCT_POSITION -> makerRelativePosition
            OPTION_1_NAME -> option1Name
            OPTION_1_VALUE -> option1Value
            OPTION_2_NAME -> option2Name
            OPTION_2_VALUE -> option2Value
            OPTION_3_NAME -> option3Name
            OPTION_3_VALUE -> option3Value
            IMAGE -> images
            PRODUCT_TYPE -> productType
            SKU -> brandCode
            TARIFF_CODE -> tariffCode
            LENGTH -> length
            WIDTH -> width
            HEIGHT -> height
            WEIGHT -> weight
            BACKORDERED_UNTIL -> backorderedUntil
            MINIMUM_ORDER_QUANTITY -> minOrderQuantity
            HAS_TESTERS -> hasTesters
            TESTER_PRICE -> testerPriceCents
            FABRIC_CONTENT -> fabricContent
            CARE_INSTRUCTIONS -> careInstructions
            APPAREL_SEASON -> apparelSeason
            MADE_IN_COUNTRY -> madeInCountry
            ALLOW_SALES_WHEN_OUT_OF_STOCK -> allowSalesWhenOutOfStock
            HAS_CAD_PRICES -> hasCADPrices
            HAS_GBP_PRICES -> hasGBPPrices
            HAS_EUR_PRICES -> hasEURPrices
        }
    }
}
