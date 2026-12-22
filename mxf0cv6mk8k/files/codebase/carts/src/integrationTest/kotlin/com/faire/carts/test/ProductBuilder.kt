package com.faire.carts.test

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.carts.TestSetupHelper
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.google.common.collect.Sets
import jakarta.inject.Inject
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import com.faire.proto.currency.CurrencyUnit as CurrencyUnitProto

private const val DEFAULT_WHOLESALE_PRICE = 20_00L
private const val DEFAULT_RETAIL_PRICE = 40_00L
private val defaultProductOptionPrices = listOf(
    ProductOption.Price(
        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
        wholesalePrice = moneyOf(DEFAULT_WHOLESALE_PRICE, CurrencyUnit.USD),
        retailPrice = moneyOf(DEFAULT_RETAIL_PRICE, CurrencyUnit.USD),
    ),
)

internal class ProductBuilder @Inject internal constructor(
    private val testSetupHelper: TestSetupHelper,
    private val clock: Clock,
) {
    private val token: Token<PRODUCT> = Token.generate()
    private var unitMultiplier: Long = 6L
    private var minOrderQuantity: Long = 1L
    private var perStyleMinOrderQuantity: Long = 0L
    private var availableUnits: Long? = null
    private var preorderable = false
    private var allowSalesWhenOutOfStock = false
    private var expectedShipDate: DateTime? = null
    private var expectedShipWindowDays: Int? = null
    private var testerPrices: List<ProductEvent.TesterPrice> = listOf()
    private val customizations: MutableList<ProductEvent.Customization> = mutableListOf()
    private val variations: MutableList<OptionVariation> = mutableListOf()
    private var name: String? = null
    private var taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null
    private var nonReturnableReason: Product.NonReturnableReason? = null
    private var customizationContentHash: String? = null

    /**
     * If used, these prices will be set identically on all the Options
     */
    private val productWidePrices = mutableListOf<ProductOption.Price>()

    fun setName(name: String): ProductBuilder {
        this.name = name
        return this
    }

    fun setMinOrderQuantity(minOrderQuantity: Long): ProductBuilder {
        this.minOrderQuantity = minOrderQuantity
        return this
    }

    fun setUnitMultiplier(unitMultiplier: Long): ProductBuilder {
        this.unitMultiplier = unitMultiplier
        return this
    }

    fun setPerStyleMinOrderQuantity(moq: Long): ProductBuilder {
        this.perStyleMinOrderQuantity = moq
        return this
    }

    fun setPricesByWholesale(
        wholesalePriceUsdCents: Long?,
    ): ProductBuilder {
        val wholesalePrice = wholesalePriceUsdCents?.let { moneyOf(it, CurrencyUnit.USD) }
        val retailPrice = wholesalePriceUsdCents?.let { moneyOf(it * 2, CurrencyUnit.USD) }
        val newPrice = ProductOption.Price(
            wholesalePrice = wholesalePrice,
            retailPrice = retailPrice,
            geoConstraint = GeoConstraint(ISO3166Alpha3.USA),
        )
        setPrices(listOf(newPrice))

        return this
    }

    fun setPrices(
        prices: List<ProductOption.Price>,
    ): ProductBuilder {
        this.productWidePrices.addAll(prices)
        return this
    }

    fun setTesterPriceCents(testerPriceCents: Long): ProductBuilder {
        testerPrices = listOf(
            ProductEvent.TesterPrice(
                version = 0,
                country = Country.USA,
                countryGroup = null,
                testerPrice = moneyOf(testerPriceCents, CurrencyUnitProto.USD),
            ),
        )

        return this
    }

    fun setTesterPrice(testerPrice: FaireMoney): ProductBuilder {
        testerPrices = listOf(
            ProductEvent.TesterPrice(
                version = 0,
                country = Country.USA,
                countryGroup = null,
                testerPrice = testerPrice,
            ),
        )

        return this
    }

    fun addProductOptionVariant(
        variationName: String,
        variationValue: String,
        orderabilityType: ProductOption.OrderabilityType? = null,
        expectedShipDate: DateTime? = null,
        expectedShipWindowDays: Int? = null,
        brandCode: String? = null,
        physicalMeasurements: Measurements? = null,
        caseMeasurements: Measurements? = null,
        priceSetup: PriceBuilder.() -> Unit = {},
    ): ProductBuilder {
        variations += OptionVariation(
            name = variationName,
            value = variationValue,
            priceSetup = priceSetup,
            orderabilityType = orderabilityType,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            brandCode = brandCode,
            physicalMeasurements = physicalMeasurements,
            caseMeasurements = caseMeasurements,
        )
        return this
    }

    fun addOrderabilityProductOption(
        variations: Map<String, String>,
        orderabilityType: ProductOption.OrderabilityType? = null,
    ): ProductBuilder {
        for ((name, value) in variations) {
            addProductOptionVariant(name, value, orderabilityType)
        }

        return this
    }

    fun addProductCustomization(proto: ProductCustomization): ProductBuilder {
        customizations += ProductEvent.Customization(
            token = Token.generate(),
            type = proto.type ?: CustomizationType.TEXT,
            required = proto.required ?: false,
            minOrderQuantity = proto.minOrderQuantity ?: 1L,
            additionalCharges = proto.additionalCharges.ifEmpty {
                listOf(
                    ProductCustomizationAdditionalCharge(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        additionalCharge = moneyOf(0, CurrencyUnit.USD),
                    ),
                )
            },
            active = proto.active ?: true,
            retailerInputMaxChars = proto.retailerInputMaxChars,
            allowedValueTokens = proto.allowedValues.ifEmpty { null }
                ?.map { it.token!!.toToken<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>() },
            orderIndex = customizations.size,
        )

        return this
    }

    fun makePreorderable(
        expectedShipDate: DateTime = clock.currentDateTime().plusDays(30),
        expectedShipWindowDays: Int? = null,
    ): ProductBuilder {
        preorderable = true
        this.expectedShipDate = expectedShipDate
        this.expectedShipWindowDays = expectedShipWindowDays
        return this
    }

    fun setAllowSalesWhenOutOfStock(allow: Boolean): ProductBuilder {
        this.allowSalesWhenOutOfStock = allow
        return this
    }

    fun setAvailableUnits(availableUnits: Long): ProductBuilder {
        this.availableUnits = availableUnits
        return this
    }

    fun setTaxonomyTypeToken(taxonomyTypeToken: Token<TAXONOMY_TYPE>): ProductBuilder {
        this.taxonomyTypeToken = taxonomyTypeToken
        return this
    }

    fun setNonReturnableReason(nonReturnableReason: Product.NonReturnableReason?): ProductBuilder {
        this.nonReturnableReason = nonReturnableReason
        return this
    }

    fun contentHash(hash: String): ProductBuilder {
        this.customizationContentHash = hash
        return this
    }

    fun build(brandEvent: BrandEvent): TestSetupProduct {
        val customizationsToPublish = if (customizationContentHash != null) {
            customizations.map { it.copy(contentHash = customizationContentHash) }
        } else {
            customizations
        }

        val productEvent = testSetupHelper.publishProduct(
            token = token,
            name = name ?: "Product $token",
            brandToken = brandEvent.token,
            unitMultiplier = unitMultiplier,
            minOrderQuantity = minOrderQuantity.coerceAtLeast(unitMultiplier),
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            testerPrices = testerPrices,
            preorderable = preorderable,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            customizations = customizationsToPublish,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            taxonomyTypeToken = taxonomyTypeToken,
            nonReturnableReason = nonReturnableReason,
        )

        val optionEvents = buildOptions(productEvent)

        return TestSetupProduct(
            productEvent = productEvent,
            options = optionEvents,
        )
    }

    private fun buildOptions(productEvent: ProductEvent): List<ProductOptionEvent> {
        val prices = productWidePrices.ifEmpty { defaultProductOptionPrices }

        return if (variations.isEmpty()) {
            listOf(
                testSetupHelper.createProductOption(
                    productToken = productEvent.token,
                    prices = prices,
                    availableUnits = availableUnits,
                    expectedShipDate = productEvent.expectedShipDate,
                    expectedShipWindowDays = productEvent.expectedShipWindowDays,
                    orderabilityType = getOrderabilityType(productEvent),
                    physicalMeasurements = Measurements(
                        massUnit = MassUnit.POUNDS,
                        weight = 10.0,
                        distanceUnit = DistanceUnit.INCHES,
                        length = 3.0,
                        width = 2.0,
                        height = 1.0,
                    ),
                ),
            )
        } else {
            val variantsByName = variations.groupBy { it.name }
            val variantSets = variantsByName.values.map { it.toSet() }
            val variantLists = Sets.cartesianProduct(variantSets)

            variantLists.map { variants ->
                val styleVariations = variants.filterNot { it.name == SIZE_VARIATION_NAME }.sortedBy { it.name }
                val sizeVariation = variants.firstOrNull { it.name == SIZE_VARIATION_NAME }

                val variationFieldsByLocale = mapOf(
                    LocaleKey.ENGLISH to VariationFields(
                        styleName = styleVariations.joinToString(", ") { it.value },
                        styleGroupName = sizeVariation?.value.orEmpty(),
                    ),
                )

                // Emitted so carts replicates product_option_variations, which is what the style key is
                // built from. The type matters as much as the rows: the key covers every non-SIZE variation,
                // and an untyped size row replicates as CUSTOM, which would give each size its own style and
                // enforce the per-style minimum per size instead.
                val productVariations = variants.map { variant ->
                    ProductOptionEvent.ProductVariation(
                        name = variant.name,
                        value = variant.value,
                        type = if (variant.name == SIZE_VARIATION_NAME) {
                            ProductVariationType.SIZE
                        } else {
                            ProductVariationType.CUSTOM
                        },
                    )
                }

                val productOptionName =
                    (styleVariations + listOfNotNull(sizeVariation)).joinToString(" / ") { it.value }

                val variant = variants.first()
                testSetupHelper.createProductOption(
                    name = productOptionName,
                    productToken = productEvent.token,
                    availableUnits = availableUnits,
                    prices = variant.getPrices(productWidePrices),
                    variationFieldsByLocale = variationFieldsByLocale,
                    productVariations = productVariations,
                    expectedShipDate = variant.expectedShipDate ?: productEvent.expectedShipDate,
                    expectedShipWindowDays = variant.expectedShipWindowDays ?: productEvent.expectedShipWindowDays,
                    orderabilityType = variant.orderabilityType ?: getOrderabilityType(productEvent),
                    brandCode = variant.brandCode,
                )
            }
        }
    }

    private fun getOrderabilityType(productEvent: ProductEvent): ProductOption.OrderabilityType {
        return if (productEvent.preorderable) {
            ProductOption.OrderabilityType.PREORDER
        } else {
            ProductOption.OrderabilityType.IMMEDIATE
        }
    }
}

internal data class TestSetupProduct(
    val productEvent: ProductEvent,
    val options: List<ProductOptionEvent>,
) {
    val token: Token<PRODUCT>
        get() = productEvent.token

    val name: String
        get() = productEvent.name

    val unitMultiplier: Long
        get() = productEvent.unitMultiplier

    val customizations: List<ProductEvent.Customization>
        get() = productEvent.customizations

    val testerPrices: List<ProductEvent.TesterPrice>
        get() = productEvent.testerPrices

    fun getOption(variation: String): ProductOptionEvent {
        return options
            .first { optionEvent ->
                (optionEvent.name == variation) || (
                    optionEvent.variationFieldsByLocale.values.any { fields ->
                        fields.styleName == variation || fields.styleGroupName == variation
                    }
                    )
            }
    }

    fun toCartItemForUpdate(quantity: Long): UpdateCartRequestV2.CartItemForUpdate {
        return UpdateCartRequestV2.CartItemForUpdate(
            productOptionToken = options.first().token.id,
            quantity = quantity,
        )
    }

    fun toCartItemForUpdate(
        productOptionEvent: ProductOptionEvent,
        quantity: Long,
    ): UpdateCartRequestV2.CartItemForUpdate {
        return UpdateCartRequestV2.CartItemForUpdate(
            productOptionToken = productOptionEvent.token.id,
            quantity = quantity,
        )
    }

    fun toProductBasedCollectionItem(): ProductBasedCollectionEvent.ItemV2 {
        return ProductBasedCollectionEvent.ItemV2(
            token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id,
            productToken = this.token.id,
            ordering = null,
        )
    }
}

internal class PriceBuilder(
    private val productWidePrices: List<ProductOption.Price>,
) {
    private var wholesalePriceCents: Long = DEFAULT_WHOLESALE_PRICE
    private var retailPriceCents: Long = DEFAULT_RETAIL_PRICE
    private var isDirty: Boolean = false

    fun wholesalePriceCents(cents: Long) {
        this.wholesalePriceCents = cents
        isDirty = true
    }

    fun retailPriceCents(cents: Long) {
        this.retailPriceCents = cents
        isDirty = true
    }

    fun getPrices(): List<ProductOption.Price> {
        return if (isDirty || productWidePrices.isEmpty()) {
            listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(wholesalePriceCents, CurrencyUnit.USD),
                    retailPrice = moneyOf(retailPriceCents, CurrencyUnit.USD),
                ),
            )
        } else {
            productWidePrices
        }
    }
}

/** The variation dimension this builder treats as size; everything else composes the style name. */
private const val SIZE_VARIATION_NAME = "size"

private data class OptionVariation(
    val name: String,
    val value: String,
    val priceSetup: PriceBuilder.() -> Unit,
    val orderabilityType: ProductOption.OrderabilityType?,
    val expectedShipDate: DateTime?,
    val expectedShipWindowDays: Int?,
    val brandCode: String?,
    val physicalMeasurements: Measurements? = null,
    val caseMeasurements: Measurements? = null,
) {
    fun getPrices(productWidePrices: List<ProductOption.Price>): List<ProductOption.Price> {
        val builder = PriceBuilder(productWidePrices)
        builder.priceSetup()
        return builder.getPrices()
    }
}

internal fun ProductOptionEvent.findPrice(country: ISO3166Alpha3): ProductOption.Price? {
    return prices.firstOrNull { it.geoConstraint?.country == country }
}

internal fun ProductOptionEvent.toCartItemForUpdate(quantity: Long): UpdateCartRequestV2.CartItemForUpdate {
    return UpdateCartRequestV2.CartItemForUpdate(
        productOptionToken = token.id,
        quantity = quantity,
    )
}
