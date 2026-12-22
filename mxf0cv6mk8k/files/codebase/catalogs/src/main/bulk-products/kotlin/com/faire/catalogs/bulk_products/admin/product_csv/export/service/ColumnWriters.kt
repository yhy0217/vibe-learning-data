package com.faire.catalogs.bulk_products.admin.product_csv.export.service

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.ShorthandColumnWriter.FieldSerializationStrategy.WriteCommonValueInProductRow
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.ShorthandColumnWriter.FieldSerializationStrategy.WriteValuesInOptionRows
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType
import com.faire.catalogs.bulk_products.admin.product_csv.service.Constants.PRODUCT_CSV_DATE_FORMAT
import com.faire.common.toDateTime
import com.faire.core.money.moneyOf
import com.faire.core.protos.findPrice
import com.faire.core.protos.weight
import com.faire.csv.columns.ColumnType
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.product.ApparelAttributeSlugs
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductOption
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit
import org.joda.time.DateTime

internal interface ColumnWriter {
    val columnType: ColumnType
    val numberOfCells: Int
    fun writeProductCells(product: Product): List<String>
    fun writeOptionCells(option: ProductOption, product: Product): List<String>
}

internal abstract class SingleColumnWriter : ColumnWriter {
    open fun writeProductCell(product: Product): String? = null
    open fun writeOptionCell(product: Product, option: ProductOption): String? = null

    override val numberOfCells = 1
    override fun writeProductCells(product: Product): List<String> {
        val cell = writeProductCell(product) ?: ""
        return listOf(cell)
    }

    override fun writeOptionCells(option: ProductOption, product: Product): List<String> {
        val cell = writeOptionCell(product, option) ?: ""
        return listOf(cell)
    }
}

internal object TokenColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.TOKEN
    override fun writeProductCell(product: Product): String? = product.token
    override fun writeOptionCell(product: Product, option: ProductOption): String? = option.token
}

internal object ProductNameColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.NAME
    override fun writeProductCell(product: Product): String? = product.name
}

internal object DescriptionColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.DESCRIPTION
    override fun writeProductCell(product: Product): String? = product.description
}

internal object FabricColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.FABRIC_CONTENT
    override fun writeProductCell(product: Product): String? =
        product.productInformation.firstOrNull {
            it.fieldName == APPAREL_FABRIC_CONTENT
        }?.fieldContent
}

internal object CareInstructionColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.CARE_INSTRUCTIONS
    override fun writeProductCell(product: Product): String? =
        product.attributeValues.firstOrNull { taxonomyAttributeAndValues ->
            taxonomyAttributeAndValues.attribute!!.slug == ApparelAttributeSlugs.CARE_INSTRUCTIONS.id
        }?.values?.firstOrNull()?.value_
}

internal object ApparelSeasonColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.APPAREL_SEASON
    override fun writeProductCell(product: Product): String? =
        product.attributeValues.firstOrNull { taxonomyAttributeAndValues ->
            taxonomyAttributeAndValues.attribute!!.slug == ApparelAttributeSlugs.SEASON.id
        }?.values?.firstOrNull()?.value_
}

internal object MadeInCountryColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.MADE_IN_COUNTRY
    override fun writeProductCell(product: Product): String? = product.madeInCountry
}

internal object ActiveColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.ACTIVE
    override fun writeProductCell(product: Product): String =
        (product.lifecycleState == Product.LifecycleState.PUBLISHED).toCsvString()

    override fun writeOptionCell(product: Product, option: ProductOption): String =
        (option.lifecycleState == Product.LifecycleState.PUBLISHED).toCsvString()
}

internal object SkuColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.SKU
    override fun extractOptionValue(option: ProductOption): String? = option.brandCode
}

internal object TariffCodeColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.TARIFF_CODE
    override fun extractOptionValue(option: ProductOption): String? = option.tariffCode
}

internal abstract class ShorthandColumnWriter : SingleColumnWriter() {
    abstract fun extractOptionValue(option: ProductOption): String?

    private fun commonOptionValueOrNull(product: Product): String? {
        val values = product.options.map(this::extractOptionValue)
        val firstValue = values.first()
        if (values.all { it == firstValue }) {
            return firstValue
        }
        return null
    }

    override fun writeProductCell(product: Product): String? {
        return when (val serializationStrategy = getShorthandStrategy(product)) {
            is WriteCommonValueInProductRow -> serializationStrategy.commonValue
            is WriteValuesInOptionRows -> null
        }
    }

    override fun writeOptionCell(product: Product, option: ProductOption): String? {
        return when (getShorthandStrategy(product)) {
            is WriteCommonValueInProductRow -> null
            is WriteValuesInOptionRows -> extractOptionValue(option)
        }
    }

    private fun getShorthandStrategy(product: Product): FieldSerializationStrategy {
        val commonValue = commonOptionValueOrNull(product)
        return when {
            commonValue != null -> WriteCommonValueInProductRow(commonValue)
            else -> WriteValuesInOptionRows
        }
    }

    sealed interface FieldSerializationStrategy {
        data object WriteValuesInOptionRows : FieldSerializationStrategy

        data class WriteCommonValueInProductRow(
            val commonValue: String,
        ) : FieldSerializationStrategy
    }
}

internal class WholesalePriceColumnWriter(private val moneyFormatter: MoneyFormatter) : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.WHOLESALE_PRICE
    override fun extractOptionValue(option: ProductOption): String? {
        return option.findPrice(ISO3166Alpha3.USA)?.wholesalePrice?.let { moneyFormatter.format(it, showCents = NONZERO) }
    }
}

internal class RetailPriceColumnWriter(private val moneyFormatter: MoneyFormatter) : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.RETAIL_PRICE
    override fun extractOptionValue(option: ProductOption): String? {
        return option.findPrice(ISO3166Alpha3.USA)?.retailPrice?.let { moneyFormatter.format(it, showCents = NONZERO) }
    }
}

internal object HasCadPricesColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.HAS_CAD_PRICES
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .any { it.isCanadian() }
            .toCsvString()
    }
}

internal class WholesaleCADPriceColumnWriter(private val moneyFormatter: MoneyFormatter) : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.CAN_WHOLESALE_PRICE_CAD
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .singleOrNull { it.isCanadian() }
            ?.wholesalePrice
            ?.let { moneyFormatter.format(it, showCents = NONZERO) }
    }
}

internal class RetailCADPriceColumnWriter(private val moneyFormatter: MoneyFormatter) : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.CAN_RETAIL_PRICE_CAD
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .singleOrNull { it.isCanadian() }
            ?.retailPrice
            ?.let { moneyFormatter.format(it, showCents = NONZERO) }
    }
}

internal object HasGbpPricesColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.HAS_GBP_PRICES
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .any { it.isForUnitedKingdom() }
            .toCsvString()
    }
}

internal class WholesaleGBPPriceColumnWriter(private val moneyFormatter: MoneyFormatter) : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.GBR_WHOLESALE_PRICE_GBP
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .singleOrNull { it.isForUnitedKingdom() }
            ?.wholesalePrice
            ?.let { moneyFormatter.format(it, showCents = NONZERO) }
    }
}

internal class RetailGBPPriceColumnWriter(private val moneyFormatter: MoneyFormatter) : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.GBR_RETAIL_PRICE_GBP
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .singleOrNull { it.isForUnitedKingdom() }
            ?.retailPrice
            ?.let { moneyFormatter.format(it, showCents = NONZERO) }
    }
}

internal object HasEurPricesColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.HAS_EUR_PRICES
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .any { it.isForEuropeanUnion() }
            .toCsvString()
    }
}

internal class WholesaleEurPriceColumnWriter(private val moneyFormatter: MoneyFormatter) : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.EU_WHOLESALE_PRICE_EUR
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .singleOrNull { it.isForEuropeanUnion() }
            ?.wholesalePrice
            ?.let { moneyFormatter.format(it, showCents = NONZERO) }
    }
}

internal class RetailEurPriceColumnWriter(private val moneyFormatter: MoneyFormatter) : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.EU_RETAIL_PRICE_EUR
    override fun extractOptionValue(option: ProductOption): String? {
        return option.prices
            .singleOrNull { it.isForEuropeanUnion() }
            ?.retailPrice
            ?.let { moneyFormatter.format(it, showCents = NONZERO) }
    }
}

internal object CaseSizeColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.CASE_SIZE
    override fun writeProductCell(product: Product): String? = product.unitMultiplier?.toString()
}

internal object MinOrderQuantityColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.MINIMUM_ORDER_QUANTITY
    override fun writeProductCell(product: Product): String? = product.minOrderQuantity?.toString()
}

internal object AvailableUnitsColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.AVAILABLE_UNITS
    override fun extractOptionValue(option: ProductOption): String? = option.availableUnits?.toString()
}

internal object LengthColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.LENGTH
    override fun extractOptionValue(option: ProductOption): String? = option.measurements?.length?.toString()
}

internal object WidthColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.WIDTH
    override fun extractOptionValue(option: ProductOption): String? = option.measurements?.width?.toString()
}

internal object HeightColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.HEIGHT
    override fun extractOptionValue(option: ProductOption): String? = option.measurements?.height?.toString()
}

internal object WeightColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.WEIGHT
    override fun extractOptionValue(option: ProductOption): String? {
        return option.measurements?.weight(MassUnit.POUNDS)?.toString()
    }
}

internal object AllowSalesWhenOutOfStockColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.ALLOW_SALES_WHEN_OUT_OF_STOCK
    override fun writeProductCell(product: Product): String? = product.allowSalesWhenOutOfStock?.toCsvString()
}

internal object PreorderableColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.PREORDERABLE
    override fun writeProductCell(product: Product): String? = product.preorderable?.toCsvString()
}

internal object ExpectedShipDateColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.EXPECTED_SHIP_DATE
    override fun writeProductCell(product: Product): String? = product.expectedShipDate?.toDateTime()?.toCsvString()
}

internal object OrderByDateColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.ORDER_BY_DATE
    override fun writeProductCell(product: Product): String? = product.orderByDate?.toDateTime()?.toCsvString()
}

internal object BackorderedUntilColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.BACKORDERED_UNTIL
    override fun writeProductCell(product: Product): String? {
        return product.backorderedUntilDate?.toDateTime()?.toCsvString()
    }

    override fun writeOptionCell(product: Product, option: ProductOption): String? {
        return option.backorderedUntilDate?.toDateTime()?.toCsvString()
    }
}

private fun DateTime.toCsvString(): String = this.toString(PRODUCT_CSV_DATE_FORMAT)

internal object Option1NameColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.OPTION_1_NAME
    override fun extractOptionValue(option: ProductOption): String? = option.variations.getOrNull(0)?.name
}

internal object Option1ValueColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.OPTION_1_VALUE
    override fun writeOptionCell(product: Product, option: ProductOption): String? =
        option.variations.getOrNull(0)?.value_
}

internal object Option2NameColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.OPTION_2_NAME
    override fun extractOptionValue(option: ProductOption): String? = option.variations.getOrNull(1)?.name
}

internal object Option2ValueColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.OPTION_2_VALUE
    override fun writeOptionCell(product: Product, option: ProductOption): String? =
        option.variations.getOrNull(1)?.value_
}

internal object Option3NameColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.OPTION_3_NAME
    override fun extractOptionValue(option: ProductOption): String? = option.variations.getOrNull(2)?.name
}

internal object Option3ValueColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.OPTION_3_VALUE
    override fun writeOptionCell(product: Product, option: ProductOption): String? =
        option.variations.getOrNull(2)?.value_
}

internal object HasTestersColumnWriter : ShorthandColumnWriter() {
    override val columnType = ProductColumnType.HAS_TESTERS
    override fun extractOptionValue(option: ProductOption): String? = option.hasTesters?.toCsvString()
}

internal class TesterPriceColumnWriter(private val moneyFormatter: MoneyFormatter) : SingleColumnWriter() {
    override val columnType = ProductColumnType.TESTER_PRICE

    override fun writeProductCell(product: Product): String? =
        product.testerPrice?.let { moneyFormatter.format(it, showCents = NONZERO) }
            ?: product.testerPriceCents?.let { moneyFormatter.format(moneyOf(it, CurrencyUnit.USD), showCents = NONZERO) }
            ?: product.testerPrices.firstOrNull { tester ->
                tester.geoConstraint == USA_GEOCONSTRAINT
            }?.let { moneyFormatter.format(it.testerPrice!!, showCents = NONZERO) }
}

internal class ImageColumnsWriter(
    override val numberOfCells: Int,
) : ColumnWriter {
    override val columnType = ProductColumnType.IMAGE

    override fun writeProductCells(product: Product): List<String> {
        val images = product.images
        val heroImage = images.firstOrNull { it.type == HERO }
        val otherImages = images.filter { it.type != HERO }
        val sortedImages = listOfNotNull(heroImage) + otherImages
        val imageUrls = sortedImages.map { it.url!! }
        return rightPadWithEmptyStrings(imageUrls, size = numberOfCells)
    }

    override fun writeOptionCells(option: ProductOption, product: Product): List<String> {
        val image = option.images.firstOrNull()
        val imageUrls = listOfNotNull(image?.url)
        return rightPadWithEmptyStrings(imageUrls, size = numberOfCells)
    }
}

internal object ProductTypeColumnWriter : SingleColumnWriter() {
    override val columnType = ProductColumnType.PRODUCT_TYPE
    override fun writeProductCell(product: Product): String? {
        return product.taxonomyType?.name
    }
}

private fun Boolean.toCsvString(): String {
    return if (this) "True" else "False"
}

private fun rightPadWithEmptyStrings(list: List<String>, size: Int): List<String> {
    require(list.size <= size)
    return list + generateSequence { "" }.take(size - list.size)
}

private fun ProductOption.Price.isCanadian(): Boolean {
    return geoConstraint!!.country == ISO3166Alpha3.CAN
}

private fun ProductOption.Price.isForUnitedKingdom(): Boolean {
    return geoConstraint!!.country == ISO3166Alpha3.GBR
}

private fun ProductOption.Price.isForEuropeanUnion(): Boolean {
    return geoConstraint!!.countryGroup == CountryGroup.EUROPEAN_UNION
}
