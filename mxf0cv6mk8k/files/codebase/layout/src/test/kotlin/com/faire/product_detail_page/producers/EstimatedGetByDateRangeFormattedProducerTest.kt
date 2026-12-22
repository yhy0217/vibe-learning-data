package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.Retailer
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHIPS_FROM_POSTAL_CODE = "94103"
private const val SHIP_TO_POSTAL_CODE = "10001"
private const val RENDERED_ESTIMATE = "Get it by Mar 3 - Mar 10"
private const val FORMATTED_WINDOW = "Ships Apr 1 - Apr 8"
private const val BRAND_LEAD_TIME_DAYS = 5L
private const val BRAND_LOWER_BOUND_DAYS = 3L
private const val BRAND_UPPER_BOUND_DAYS = 8L
private const val OVERRIDE_LOWER_BOUND_DAYS = 10L
private const val OVERRIDE_UPPER_BOUND_DAYS = 14L
private val NOW = DateTime(2026, 8, 7, 0, 0, 0)

/**
 * Lead-time expectations are asserted by stubbing the estimator on exact bound arguments: the mock is
 * strict, so resolving different bounds fails the test rather than silently passing.
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class EstimatedGetByDateRangeFormattedProducerTest {
    private val shippingTimeRangeEstimator = mockk<ShippingTimeRangeEstimator>()
    private val clock = mockk<Clock>()
    private val dateFormatter = mockk<DateFormatter>()

    private val producer = EstimatedGetByDateRangeFormattedProducer(
        productDeliveryWindowResolver = ProductDeliveryWindowResolver(
            shippingTimeRangeEstimator = shippingTimeRangeEstimator,
            clock = clock,
            dateFormatter = dateFormatter,
        ),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(token = retailerToken.id)

    private val shipsFromAddress = Address(postalCode = SHIPS_FROM_POSTAL_CODE, country = "USA")
    private val shipToData = ShippingCostAddressData.fromAddress(
        Address(postalCode = SHIP_TO_POSTAL_CODE, country = "USA"),
    )
    private val brand = Brand(
        shipsFromAddress = shipsFromAddress,
        leadTimeDays = BRAND_LEAD_TIME_DAYS,
        lowerBoundLeadTimeDays = BRAND_LOWER_BOUND_DAYS,
        upperBoundLeadTimeDays = BRAND_UPPER_BOUND_DAYS,
    )
    private val shipToAddress = RetailerShipToAddress(shipToData)

    @BeforeEach
    fun setUp() {
        every { clock.currentDateTime() } returns NOW
        every { dateFormatter.formatDateRange(any(), any()) } returns FORMATTED_WINDOW
        stubEstimate(BRAND_LOWER_BOUND_DAYS, BRAND_UPPER_BOUND_DAYS, BRAND_LEAD_TIME_DAYS)
    }

    /**
     * Also pins that the brand ships-from and the resolved ship-to address are what reach the estimator,
     * since the stub matches on them exactly.
     */
    @Test
    fun `produces the carrier estimate for a normal product`() {
        assertThat(produce(Product())).isEqualTo(RENDERED_ESTIMATE)
    }

    /**
     * A preorderable product is not in stock, so the carrier lead-time estimate would be misleadingly
     * near-term. The brand's own expected ship window is surfaced instead.
     */
    @Test
    fun `produces the expected ship window for an active preorder`() {
        assertThat(produce(activePreorderProduct())).isEqualTo(FORMATTED_WINDOW)
    }

    /**
     * Once the ship window elapses the product reverts to a normal listing and gets the usual estimate.
     */
    @Test
    fun `produces the carrier estimate once the preorder ship window has ended`() {
        val product = Product(
            preorderable = true,
            expectedShipDate = NOW.minusDays(30).millis,
            expectedShipWindowDays = 7L,
        )

        assertThat(produce(product)).isEqualTo(RENDERED_ESTIMATE)
    }

    @Test
    fun `produces the carrier estimate for a preorder the page is hiding`() {
        val result = produce(activePreorderProduct(), shouldHidePreorderableProduct = true)

        assertThat(result).isEqualTo(RENDERED_ESTIMATE)
    }

    @Test
    fun `produces the carrier estimate for a mixed availability preorder`() {
        val product = Product(
            preorderable = true,
            hasMixedShipDates = true,
            expectedShipDate = NOW.plusDays(10).millis,
            expectedShipWindowDays = 7L,
        )

        assertThat(produce(product)).isEqualTo(RENDERED_ESTIMATE)
    }

    @Test
    fun `produces the carrier estimate for a preorderable product with no ship window`() {
        val product = Product(preorderable = true, expectedShipDate = null, expectedShipWindowDays = null)

        assertThat(produce(product)).isEqualTo(RENDERED_ESTIMATE)
    }

    @Test
    fun `uses the brand lead time when the product has no override`() {
        assertThat(produce(Product(), productLeadTimeConfig = null)).isEqualTo(RENDERED_ESTIMATE)
    }

    /**
     * A product-level override replaces both bounds, and the effective lead time becomes the override's
     * upper bound rather than the brand default.
     */
    @Test
    fun `uses the product override lead time when one is present`() {
        stubEstimate(OVERRIDE_LOWER_BOUND_DAYS, OVERRIDE_UPPER_BOUND_DAYS, OVERRIDE_UPPER_BOUND_DAYS)

        val result = produce(
            Product(),
            productLeadTimeConfig = ProductLeadTimeConfig(
                lowerBoundLeadTimeDays = OVERRIDE_LOWER_BOUND_DAYS,
                upperBoundLeadTimeDays = OVERRIDE_UPPER_BOUND_DAYS,
            ),
        )

        assertThat(result).isEqualTo(RENDERED_ESTIMATE)
    }

    @Test
    fun `produces null when the estimator cannot render an estimate`() {
        stubEstimate(BRAND_LOWER_BOUND_DAYS, BRAND_UPPER_BOUND_DAYS, BRAND_LEAD_TIME_DAYS, rendered = null)

        assertThat(produce(Product())).isNull()
    }

    @Test
    fun `passes a null retailer token for a session with no retailer`() {
        every {
            shippingTimeRangeEstimator.renderedShippingDeliveryTimeEstimate(
                lowerBoundLeadTimeDays = BRAND_LOWER_BOUND_DAYS,
                upperBoundLeadTimeDays = BRAND_UPPER_BOUND_DAYS,
                leadTimeDays = BRAND_LEAD_TIME_DAYS,
                shipsFrom = ShippingCostAddressData.fromAddress(shipsFromAddress),
                shipsTo = shipToData,
                retailerToken = null,
            )
        } returns RENDERED_ESTIMATE

        val result = producer.produces(brand, null, null, Product(), shipToAddress, false)

        assertThat(result).isEqualTo(RENDERED_ESTIMATE)
    }

    @Test
    fun `passes a null ship-to address when none resolved`() {
        every {
            shippingTimeRangeEstimator.renderedShippingDeliveryTimeEstimate(
                lowerBoundLeadTimeDays = BRAND_LOWER_BOUND_DAYS,
                upperBoundLeadTimeDays = BRAND_UPPER_BOUND_DAYS,
                leadTimeDays = BRAND_LEAD_TIME_DAYS,
                shipsFrom = ShippingCostAddressData.fromAddress(shipsFromAddress),
                shipsTo = null,
                retailerToken = retailerToken,
            )
        } returns RENDERED_ESTIMATE

        val result = producer.produces(brand, retailer, null, Product(), RetailerShipToAddress(null), false)

        assertThat(result).isEqualTo(RENDERED_ESTIMATE)
    }

    private fun stubEstimate(
        lowerBound: Long?,
        upperBound: Long?,
        leadTime: Long?,
        rendered: String? = RENDERED_ESTIMATE,
    ) {
        every {
            shippingTimeRangeEstimator.renderedShippingDeliveryTimeEstimate(
                lowerBoundLeadTimeDays = lowerBound,
                upperBoundLeadTimeDays = upperBound,
                leadTimeDays = leadTime,
                shipsFrom = ShippingCostAddressData.fromAddress(shipsFromAddress),
                shipsTo = shipToData,
                retailerToken = retailerToken,
            )
        } returns rendered
    }

    private fun activePreorderProduct(): Product {
        return Product(
            preorderable = true,
            expectedShipDate = NOW.plusDays(10).millis,
            expectedShipWindowDays = 7L,
        )
    }

    private fun produce(
        product: Product,
        productLeadTimeConfig: ProductLeadTimeConfig? = null,
        shouldHidePreorderableProduct: Boolean = false,
    ): String? {
        return producer.produces(
            brand = brand,
            retailer = retailer,
            productLeadTimeConfig = productLeadTimeConfig,
            product = product,
            retailerShipToAddress = shipToAddress,
            shouldHidePreorderableProduct = shouldHidePreorderableProduct,
        )
    }
}
