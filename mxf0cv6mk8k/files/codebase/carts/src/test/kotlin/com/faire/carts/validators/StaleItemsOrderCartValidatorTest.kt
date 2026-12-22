package com.faire.carts.validators

import com.faire.address.Country
import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
import com.faire.carts.OrderCartValidationParams
import com.faire.carts.issues.CartItemIssuesService
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric.ExperimentBucket
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric.ExperimentBucket.CONTROL
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric.ExperimentBucket.NOT_IN_EXPERIMENT
import com.faire.carts.metrics.OrderPlacementBlockedByCartItemIssuesMetric.ExperimentBucket.TREATMENT
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK
import com.faire.proto.data.CartItemIssue.Reason.STALE_PRICE
import com.faire.proto.data.Order.FailureReason.CART_CONTAINS_STALE_ITEMS
import com.faire.settings.BucketedValue
import com.faire.settings.SettingSegmentData.ExperimentData
import com.faire.settings.Settings
import com.faire.settings.definitions.ExperimentSetting
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val CONTROL_BUCKET_NAME = "control"
private const val TREATMENT_BUCKET_NAME = "treatment"

@TagProductArea(ProductArea.CART)
@ExtendWith(TestMetricsExtension::class)
internal class StaleItemsOrderCartValidatorTest {
    private val cartItemIssuesService = mockk<CartItemIssuesService>()
    private val settings = mockk<Settings>()
    private val validator = StaleItemsOrderCartValidator(cartItemIssuesService, settings)
    private val retailer = RetailerForValidation(
        token = Token.generate<RETAILER>(),
        country = Country.USA,
        currency = USD,
        identityConfirmed = true,
        emailAddress = null,
        localeKey = null,
    )
    private val experiment = ExperimentData(
        trafficAllocationBps = 100_00L,
        buckets = listOf(),
        controlBucketName = CONTROL_BUCKET_NAME,
        terminationReason = null,
    )

    @BeforeEach
    fun setup() {
        stubExperiment(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211, CONTROL_BUCKET_NAME, owningExperiment = null)
    }

    @Test
    fun `counts one blocked order placement with both experiment buckets without recording an assignment`() {
        stubExperiment(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, TREATMENT_BUCKET_NAME, experiment)
        stubExperiment(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, TREATMENT_BUCKET_NAME, experiment)
        val outOfStockItem = CartItemForValidationFixture.create(quantity = 5L, availableUnits = 0L)
        val stalePriceItem = CartItemForValidationFixture.create(quantity = 1L, availableUnits = 5L)
        stubRecalculatedIssues(
            CartItemIssue(cartItemToken = outOfStockItem.token.id, reason = PRODUCT_OUT_OF_STOCK),
            CartItemIssue(cartItemToken = stalePriceItem.token.id, reason = STALE_PRICE),
        )

        val result = validator.validateCartItemsForOrder(
            validationParams(setOf(outOfStockItem, stalePriceItem), retailer = retailer),
        )

        with(result!!) {
            assertThat(failureReason).isEqualTo(CART_CONTAINS_STALE_ITEMS)
            assertThat(failedBrandTokens).containsExactlyInAnyOrder(outOfStockItem.brandToken, stalePriceItem.brandToken)
        }
        assertCountedOneBlockedOrderPlacement(
            skipRefetchAutoResolutionBucket = TREATMENT,
            producerGraphBucket = TREATMENT,
            skipFetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
        )
        verify(exactly = 0) { settings.getAndRecordAssignment(any<Token<RETAILER>>(), any()) }
    }

    @Test
    fun `counts a blocked order placement in the producer graph control bucket as control`() {
        stubExperiment(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, TREATMENT_BUCKET_NAME, experiment)
        stubExperiment(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, CONTROL_BUCKET_NAME, experiment)

        validateBlockedOrder(retailer)

        assertCountedOneBlockedOrderPlacement(
            skipRefetchAutoResolutionBucket = TREATMENT,
            producerGraphBucket = CONTROL,
            skipFetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
        )
    }

    @Test
    fun `counts a blocked order placement outside the producer graph traffic as not in experiment`() {
        stubExperiment(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, TREATMENT_BUCKET_NAME, experiment)
        stubExperiment(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, CONTROL_BUCKET_NAME, owningExperiment = null)

        validateBlockedOrder(retailer)

        assertCountedOneBlockedOrderPlacement(
            skipRefetchAutoResolutionBucket = TREATMENT,
            producerGraphBucket = NOT_IN_EXPERIMENT,
            skipFetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
        )
    }

    @Test
    fun `counts a blocked order placement in the skip refetch auto-resolution control bucket as control`() {
        stubExperiment(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, CONTROL_BUCKET_NAME, experiment)

        validateBlockedOrder(retailer)

        assertCountedOneBlockedOrderPlacement(
            skipRefetchAutoResolutionBucket = CONTROL,
            producerGraphBucket = NOT_IN_EXPERIMENT,
            skipFetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
        )
        verify(exactly = 0) { settings.selectBucket(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, any(), any()) }
    }

    @Test
    fun `counts a blocked order placement outside the skip refetch auto-resolution traffic as not in experiment`() {
        stubExperiment(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, CONTROL_BUCKET_NAME, owningExperiment = null)

        validateBlockedOrder(retailer)

        assertCountedOneBlockedOrderPlacement(
            skipRefetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
            producerGraphBucket = NOT_IN_EXPERIMENT,
            skipFetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
        )
    }

    @ParameterizedTest
    @CsvSource("treatment, TREATMENT", "control, CONTROL")
    fun `counts a blocked order placement in the skip fetch auto-resolution experiment by its bucket`(
        bucketName: String,
        expectedBucket: ExperimentBucket,
    ) {
        stubExperiment(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, CONTROL_BUCKET_NAME, owningExperiment = null)
        stubExperiment(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211, bucketName, experiment)

        validateBlockedOrder(retailer)

        assertCountedOneBlockedOrderPlacement(
            skipRefetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
            producerGraphBucket = NOT_IN_EXPERIMENT,
            skipFetchAutoResolutionBucket = expectedBucket,
        )
        verify(exactly = 0) { settings.getAndRecordAssignment(any<Token<RETAILER>>(), any()) }
    }

    @Test
    fun `counts a blocked order placement without a retailer as not in experiment`() {
        validateBlockedOrder(retailer = null)

        assertCountedOneBlockedOrderPlacement(
            skipRefetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
            producerGraphBucket = NOT_IN_EXPERIMENT,
            skipFetchAutoResolutionBucket = NOT_IN_EXPERIMENT,
        )
    }

    @Test
    fun `counts nothing when recalculation finds no issues`() {
        stubRecalculatedIssues()

        val result = validator.validateCartItemsForOrder(
            validationParams(setOf(CartItemForValidationFixture.create(quantity = 1L, availableUnits = 5L))),
        )

        assertThat(result).isNull()
        MetricAssert.assertThatMetric(OrderPlacementBlockedByCartItemIssuesMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `counts nothing for a brand invoice`() {
        val cartItem = CartItemForValidationFixture.create(quantity = 5L, availableUnits = 0L)
        stubRecalculatedIssues(CartItemIssue(cartItemToken = cartItem.token.id, reason = PRODUCT_OUT_OF_STOCK))

        val result = validator.validateCartItemsForOrder(validationParams(setOf(cartItem), isForBrandInvoice = true))

        assertThat(result).isNull()
        MetricAssert.assertThatMetric(OrderPlacementBlockedByCartItemIssuesMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `counts nothing for a purchase order`() {
        val cartItem = CartItemForValidationFixture.create(quantity = 5L, availableUnits = 0L)
        stubRecalculatedIssues(CartItemIssue(cartItemToken = cartItem.token.id, reason = PRODUCT_OUT_OF_STOCK))

        val result = validator.validateCartItemsForOrder(validationParams(setOf(cartItem), isForPurchaseOrder = true))

        assertThat(result).isNull()
        MetricAssert.assertThatMetric(OrderPlacementBlockedByCartItemIssuesMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun validateBlockedOrder(retailer: RetailerForValidation?) {
        val cartItem = CartItemForValidationFixture.create(quantity = 5L, availableUnits = 0L)
        stubRecalculatedIssues(CartItemIssue(cartItemToken = cartItem.token.id, reason = PRODUCT_OUT_OF_STOCK))
        validator.validateCartItemsForOrder(validationParams(setOf(cartItem), retailer = retailer))
    }

    private fun assertCountedOneBlockedOrderPlacement(
        skipRefetchAutoResolutionBucket: ExperimentBucket,
        producerGraphBucket: ExperimentBucket,
        skipFetchAutoResolutionBucket: ExperimentBucket,
    ) {
        MetricAssert.assertThatMetric(OrderPlacementBlockedByCartItemIssuesMetric)
            .withLabels(
                OrderPlacementBlockedByCartItemIssuesMetric.Labels.SKIP_REFETCH_AUTO_RESOLUTION_BUCKET withValue
                    skipRefetchAutoResolutionBucket,
                OrderPlacementBlockedByCartItemIssuesMetric.Labels.PRODUCER_GRAPH_BUCKET withValue producerGraphBucket,
                OrderPlacementBlockedByCartItemIssuesMetric.Labels.SKIP_FETCH_AUTO_RESOLUTION_BUCKET withValue
                    skipFetchAutoResolutionBucket,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun stubExperiment(
        setting: ExperimentSetting<Boolean, Token<RETAILER>>,
        bucketName: String,
        owningExperiment: ExperimentData?,
    ) {
        every { settings.selectBucket(setting, retailer.token, any()) } returns BucketedValue(
            bucketName = bucketName,
            experimentName = "default",
            owningExperiment = owningExperiment,
            jsonValue = (bucketName == TREATMENT_BUCKET_NAME).toString(),
            ratioBps = 50_00L,
        )
        every { settings.get(retailer.token, setting) } returns (bucketName == TREATMENT_BUCKET_NAME)
    }

    private fun stubRecalculatedIssues(vararg issues: CartItemIssue) {
        every { cartItemIssuesService.forceRefreshIssuesForOrder(any()) } returns issues.toSet()
    }

    private fun validationParams(
        cartItems: Set<CartItemForValidation>,
        retailer: RetailerForValidation? = null,
        isForBrandInvoice: Boolean = false,
        isForPurchaseOrder: Boolean = false,
    ): OrderCartValidationParams {
        return OrderCartValidationParams(
            cartItems = cartItems,
            retailer = retailer,
            isForPurchaseOrder = isForPurchaseOrder,
            isForBrandInvoice = isForBrandInvoice,
        )
    }
}
