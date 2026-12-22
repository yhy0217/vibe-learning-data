@file:TagProductArea(ProductArea.PRODUCTS)

package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private val PRODUCT_OPTION_EVENTS by eventIdentifier<Token<PRODUCT_OPTION>, ProductOptionEvent>()

fun ServiceEventFixture.createProductOption(
    name: String = "option name",
    optionToken: Token<PRODUCT_OPTION> = tokenGenerator.generateToken(PRODUCT_OPTION),
    productToken: Token<PRODUCT> = tokenGenerator.generateToken(PRODUCT),
    prices: List<ProductOption.Price> = listOf(
        ProductOption.Price(
            geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
            retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
        ),
    ),
    measurements: Measurements = Measurements(massUnit = MassUnit.KILOGRAMS, weight = 1.3),
    caseMeasurements: Measurements? = null,
    createdAt: DateTime = clock.currentDateTime(),
    expectedShipDate: DateTime? = null,
    expectedShipWindowDays: Int? = null,
    bestImage: Image? = null,
    images: List<Image> = listOf(),
    brandCode: String? = null,
    globalTradeItemNumber: GlobalTradeItemNumber? = null,
    productVariations: List<ProductOptionEvent.ProductVariation> = listOf(),
    brandToken: Token<BRAND> = tokenGenerator.generateToken(BRAND),
    lifecycleState: Product.LifecycleState? = null,
    saleState: Product.State = Product.State.FOR_SALE,
    backorderedUntilDate: DateTime? = null,
    orderabilityType: ProductOption.OrderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
    sizeIndex: Int? = null,
    deletedPrices: List<ProductOption.Price> = listOf(),
    soldInPrePacks: Boolean? = null,
    brandAvailability: Product.BrandAvailability? = null,
    tariffCode: String? = null,
    predictedTariffCode: String? = null,
    hasTesters: Boolean = false,
    idempotenceToken: String? = null,
    stopSellingAt: DateTime? = null,
    variationFieldsByLocale: Map<LocaleKey, VariationFields> = mapOf(),
): ProductOptionEvent {
    val result = createEvent(PRODUCT_OPTION_EVENTS, optionToken) {
        ProductOptionEvent(
            token = optionToken,
            productToken = productToken,
            version = 1L,
            lifecycleState = lifecycleState ?: Product.LifecycleState.PUBLISHED,
            state = saleState,
            brandCode = brandCode,
            globalTradeItemNumber = globalTradeItemNumber,
            wholesalePriceCents = 21_00L,
            retailPriceCents = 42_00L,
            prices = prices,
            orderabilityType = orderabilityType,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            name = name,
            brandToken = brandToken,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
            sizeIndex = sizeIndex,
            bestImage = bestImage,
            images = images,
            productVariations = productVariations,
            deletedPrices = deletedPrices,
            hasTesters = hasTesters,
            physicalMeasurements = measurements,
            caseMeasurements = caseMeasurements,
            extraDataForCatalogSync = ProductOptionEvent.ExtraDataForCatalogSync(
                idempotenceToken = idempotenceToken,
                // todo(felipe.oliveira): remove this field after PR promoting them to the top-level ProductOptionEvent
                //  is deployed across all services.
                physicalMeasurements = measurements,
                caseMeasurements = caseMeasurements,
                backorderedUntilDate = backorderedUntilDate,
                brandAvailability = Product.BrandAvailability.IN_STOCK,
                testerPriceCents = null,
                stopSellingAt = stopSellingAt,
                createdAt = createdAt,
            ),
            soldInPrePacks = soldInPrePacks,
            brandAvailability = brandAvailability ?: Product.BrandAvailability.IN_STOCK,
            variationFieldsByLocale = variationFieldsByLocale,
        )
    }

    return result
}

fun ServiceEventFixture.createProductOption(
    parentProductEvent: ProductEvent,
    baseProductOptionEvent: ProductOptionEvent,
): ProductOptionEvent {
    val productOptionToken = tokenGenerator.generateToken<PRODUCT_OPTION>(PRODUCT_OPTION)
    val productOptionEvent = baseProductOptionEvent.copy(
        token = productOptionToken,
        productToken = parentProductEvent.token,
        brandToken = parentProductEvent.brandToken,
    )
    return createEvent(PRODUCT_OPTION_EVENTS, productOptionToken) { productOptionEvent }
}

fun ServiceEventFixture.getOwningBrands(
    optionTokens: Set<Token<PRODUCT_OPTION>>,
): Map<Token<PRODUCT_OPTION>, Token<BRAND>> {
    return getEvents(PRODUCT_OPTION_EVENTS).asSequence()
        .filter { it.token in optionTokens }
        .associate { it.token to it.brandToken }
}

fun ServiceEventFixture.getProductOptions(
    productOptionTokens: Set<Token<PRODUCT_OPTION>>,
): Map<Token<PRODUCT_OPTION>, ProductOptionEvent> = getEvents(PRODUCT_OPTION_EVENTS).asSequence()
    .filter { it.token in productOptionTokens }
    .associateBy { it.token }

fun ServiceEventFixture.singleProductOptionOrNull(
    productOptionToken: Token<PRODUCT_OPTION>,
): ProductOptionEvent? = getEventOrNull(PRODUCT_OPTION_EVENTS, productOptionToken)

fun ServiceEventFixture.updateProductOption(
    productOptionToken: Token<PRODUCT_OPTION>,
    eventModifier: (productOptionEvent: ProductOptionEvent) -> ProductOptionEvent,
): ProductOptionEvent = updateEvent(PRODUCT_OPTION_EVENTS, productOptionToken, eventModifier)

fun ServiceEventFixture.getProductOptionsByBrand(brandToken: Token<BRAND>): List<ProductOptionEvent> =
    getEvents(PRODUCT_OPTION_EVENTS)
        .filter { it.brandToken == brandToken }

fun ServiceEventFixture.getProductOptionsByProduct(productToken: Token<PRODUCT>): List<ProductOptionEvent> =
    getEvents(PRODUCT_OPTION_EVENTS)
        .filter { it.productToken == productToken }

fun ServiceEventFixture.getProductTokenFromProductOptionToken(
    productOptionToken: Token<PRODUCT_OPTION>,
): Token<PRODUCT>? = getEventOrNull(PRODUCT_OPTION_EVENTS, productOptionToken)?.productToken

fun ServiceEventFixture.getBrandTokenFromProductOptionToken(
    productOptionToken: Token<PRODUCT_OPTION>,
): Token<BRAND>? = getEventOrNull(PRODUCT_OPTION_EVENTS, productOptionToken)?.brandToken
