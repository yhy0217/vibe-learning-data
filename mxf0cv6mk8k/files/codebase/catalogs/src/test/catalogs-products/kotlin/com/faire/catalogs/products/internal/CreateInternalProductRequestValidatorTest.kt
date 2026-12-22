package com.faire.catalogs.products.internal

import com.faire.api.isBadRequest
import com.faire.catalogs.products.internal.service.CreateInternalProductRequestValidator
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.common.mapToSet
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.GeoSpecificPricing
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val SUPPORTED_CURRENCIES = setOf(
    CurrencyUnit.USD,
    CurrencyUnit.CAD,
    CurrencyUnit.of("EUR"),
    CurrencyUnit.of("GBP"),
    CurrencyUnit.of("AUD"),
)
private const val SHIP_DATE_MILLIS = 1_800_000_000_000L
private const val MAX_SHIP_WINDOW_DAYS = 732L
private const val MAX_STORABLE_MILLIS = 2_147_483_647_000L
private val SUPPORTED_FAIRE_CURRENCIES = SUPPORTED_CURRENCIES.mapToSet { it.toFaireCurrencyUnit() }

private fun defaultOption(
    idempotenceToken: String? = "option_idempotence_token",
    lifecycleState: LifecycleState = PUBLISHED,
    prices: List<InternalProductOption.Price> = listOf(),
    gtin: String? = null,
    orderabilityType: OrderabilityType? = null,
    expectedShipDate: Long? = null,
    expectedShipWindowDays: Long? = null,
    stopSellingAt: Long? = null,
): CreateInternalProductOption {
    return CreateInternalProductOption(
        idempotenceToken = idempotenceToken,
        lifecycleState = lifecycleState,
        prices = prices,
        gtin = gtin,
        orderabilityType = orderabilityType,
        expectedShipDate = expectedShipDate,
        expectedShipWindowDays = expectedShipWindowDays,
        stopSellingAt = stopSellingAt,
    )
}

private fun defaultProduct(
    idempotenceToken: String? = "product_idempotence_token",
    description: String? = "a description",
    variationMap: ProductVariationMap? = null,
    options: List<CreateInternalProductOption> = listOf(),
): CreateInternalProduct {
    return CreateInternalProduct(
        idempotenceToken = idempotenceToken,
        name = "product_name",
        lifecycleState = DRAFT,
        description = description,
        variationMap = variationMap,
        options = options,
    )
}

private fun request(product: CreateInternalProduct): InternalCreateProductRequest {
    return InternalCreateProductRequest(brandToken = "b_123", product = product)
}

@TagProductArea(ProductArea.FAIRESYNC)
internal class CreateInternalProductRequestValidatorTest {
    private val geoSpecificPricing = mockk<GeoSpecificPricing>()
    private val validator = CreateInternalProductRequestValidator(geoSpecificPricing)

    @BeforeEach
    fun setUp() {
        every { geoSpecificPricing.getSupportedCurrencies() } returns SUPPORTED_CURRENCIES
    }

    @Test
    fun `throws when wholesale price is missing a currency`() {
        val price = InternalProductOption.Price(wholesalePrice = FaireMoney(amountCents = 10L))
        val product = defaultProduct(options = listOf(defaultOption(prices = listOf(price))))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest(
            "There must be a currency attached to each given price; wholesalePrice given without currency.",
        )
    }

    @Test
    fun `throws when retail price is missing a currency`() {
        val price = InternalProductOption.Price(retailPrice = FaireMoney(amountCents = 20L))
        val product = defaultProduct(options = listOf(defaultOption(prices = listOf(price))))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest(
            "There must be a currency attached to each given price; retailPrice given without currency.",
        )
    }

    @Test
    fun `does not throw for multiple supported currencies`() {
        val prices = listOf("USD", "CAD", "EUR", "GBP", "AUD").map {
            InternalProductOption.Price(wholesalePrice = moneyOf(10L, it), retailPrice = moneyOf(20L, it))
        }
        val product = defaultProduct(options = listOf(defaultOption(prices = prices)))

        assertThatCode {
            validator.validateCreateInternalProductRequest(request(product))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `throws when neither wholesale nor retail price is set`() {
        val price = InternalProductOption.Price(wholesalePrice = null, retailPrice = null)
        val product = defaultProduct(options = listOf(defaultOption(prices = listOf(price))))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("InternalProductOption.Price must contain at least one of wholesalePrice or retailPrice")
    }

    @Test
    fun `throws when wholesale and retail price currencies do not match`() {
        val price = InternalProductOption.Price(
            wholesalePrice = moneyOf(10L, currencyCode = "CAD"),
            retailPrice = moneyOf(20L, currencyCode = "USD"),
        )
        val product = defaultProduct(options = listOf(defaultOption(prices = listOf(price))))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest(
            "The wholesale price currency must match the retail price currency." +
                " Given CAD and USD respectively.",
        )
    }

    @Test
    fun `throws on unsupported wholesale currency`() {
        val price = InternalProductOption.Price(wholesalePrice = moneyOf(10L, "JPY"))
        val product = defaultProduct(options = listOf(defaultOption(prices = listOf(price))))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Only $SUPPORTED_FAIRE_CURRENCIES prices are supported; JPY given as wholesalePrice.")
    }

    @Test
    fun `throws on unsupported retail currency`() {
        val price = InternalProductOption.Price(retailPrice = moneyOf(20L, "JPY"))
        val product = defaultProduct(options = listOf(defaultOption(prices = listOf(price))))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Only $SUPPORTED_FAIRE_CURRENCIES prices are supported; JPY given as retailPrice.")
    }

    @Test
    fun `throws when any price among multiple has an unsupported currency`() {
        val prices = listOf("USD", "CAD", "JPY").map {
            InternalProductOption.Price(wholesalePrice = moneyOf(10L, it), retailPrice = moneyOf(20L, it))
        }
        val product = defaultProduct(options = listOf(defaultOption(prices = prices)))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Only $SUPPORTED_FAIRE_CURRENCIES prices are supported; JPY given as wholesalePrice.")
    }

    @Test
    fun `throws when description exceeds max length`() {
        val description = "h".repeat(65537)
        val product = defaultProduct(description = description)

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Description can not be longer than 65536; Current length = 65537")
    }

    @Test
    fun `throws when a variation value exceeds max length`() {
        val superLongVariationValue = "h".repeat(181)
        val product = defaultProduct(
            variationMap = ProductVariationMap(listOf(Entry("color", listOf(superLongVariationValue)))),
        )

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Variation value can not be longer than 180; Found color with values longer than 180.")
    }

    @Test
    fun `throws when a variation name exceeds max length`() {
        val superLongVariationName = "h".repeat(181)
        val product = defaultProduct(
            variationMap = ProductVariationMap(listOf(Entry(superLongVariationName, listOf("foo")))),
        )

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Variation name cannot be longer than 180; Found $superLongVariationName.")
    }

    @Test
    fun `throws when product idempotence token is missing`() {
        val product = defaultProduct(idempotenceToken = null)

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Must provide an idempotence token on Products!", "product.idempotenceToken")
    }

    @Test
    fun `throws when option idempotence token is missing`() {
        val product = defaultProduct(options = listOf(defaultOption(idempotenceToken = null)))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Must provide an idempotence token on Options!", "option.idempotenceToken")
    }

    @Test
    fun `throws when option lifecycle state is draft`() {
        val product = defaultProduct(options = listOf(defaultOption(lifecycleState = DRAFT)))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest("Options cannot be DRAFT", "option.lifecycleState")
    }

    @Test
    fun `throws when option gtin is invalid`() {
        val product = defaultProduct(options = listOf(defaultOption(gtin = "12345671")))

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest(
            "Invalid GTIN: [12345671] INVALID_CHECK_DIGIT",
            "option.gtin",
        )
    }
    @Test
    fun `accepts preorder fields within range`() {
        val product = defaultProduct(
            options = listOf(
                defaultOption(
                    orderabilityType = PREORDER,
                    expectedShipDate = SHIP_DATE_MILLIS,
                    expectedShipWindowDays = MAX_SHIP_WINDOW_DAYS,
                    stopSellingAt = SHIP_DATE_MILLIS,
                ),
            ),
        )

        assertThatCode {
            validator.validateCreateInternalProductRequest(request(product))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `throws when expected ship window days is out of range`() {
        val product = defaultProduct(
            options = listOf(
                defaultOption(orderabilityType = PREORDER, expectedShipWindowDays = MAX_SHIP_WINDOW_DAYS + 1),
            ),
        )

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest(
            "expectedShipWindowDays must be between 0 and $MAX_SHIP_WINDOW_DAYS; Found ${MAX_SHIP_WINDOW_DAYS + 1}.",
            "option.expectedShipWindowDays",
        )
    }

    @Test
    fun `throws when expected ship window days is negative`() {
        val product = defaultProduct(
            options = listOf(defaultOption(orderabilityType = PREORDER, expectedShipWindowDays = -1L)),
        )

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest(
            "expectedShipWindowDays must be between 0 and $MAX_SHIP_WINDOW_DAYS; Found -1.",
            "option.expectedShipWindowDays",
        )
    }

    @Test
    fun `throws when expected ship date is not a storable timestamp`() {
        val product = defaultProduct(
            options = listOf(defaultOption(orderabilityType = PREORDER, expectedShipDate = -1L)),
        )

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest(
            "option.expectedShipDate must be between 0 and $MAX_STORABLE_MILLIS; Found -1.",
            "option.expectedShipDate",
        )
    }

    @Test
    fun `throws when stop selling at is not a storable timestamp`() {
        val product = defaultProduct(
            options = listOf(defaultOption(orderabilityType = PREORDER, stopSellingAt = MAX_STORABLE_MILLIS + 1)),
        )

        assertThatThrownBy {
            validator.validateCreateInternalProductRequest(request(product))
        }.isBadRequest(
            "option.stopSellingAt must be between 0 and $MAX_STORABLE_MILLIS; Found ${MAX_STORABLE_MILLIS + 1}.",
            "option.stopSellingAt",
        )
    }

    @Test
    fun `ignores preorder fields on options that are not preorders`() {
        val product = defaultProduct(
            options = listOf(
                defaultOption(
                    expectedShipDate = -1L,
                    expectedShipWindowDays = -1L,
                    stopSellingAt = -1L,
                ),
            ),
        )

        assertThatCode {
            validator.validateCreateInternalProductRequest(request(product))
        }.doesNotThrowAnyException()
    }
}
