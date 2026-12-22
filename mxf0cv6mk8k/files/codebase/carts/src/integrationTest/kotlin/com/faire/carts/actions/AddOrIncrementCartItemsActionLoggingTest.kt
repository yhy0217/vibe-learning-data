package com.faire.carts.actions

import com.faire.TestInalyticsServiceClient
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.proto.AddOrIncrementCartItemsRequest.IncrementItem
import com.faire.carts.proto.AddOrIncrementCartItemsResponse
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.UpdateCartClientData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.Surface
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * More detailed test are covered in CartClientEventsLoggerTest. This test just ensures that the logging calls are made from these APIs.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AddOrIncrementCartItemsActionLoggingTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var inalyticsServiceClient: TestInalyticsServiceClient

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var testBrandToken: Token<BRAND>
    private lateinit var testProductToken: Token<PRODUCT>
    private lateinit var testProductOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()

        // Create a brand with 2 products, 1 product option per product
        testBrandToken = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L).token
        val brandProducts = listOf(
            testSetupHelper.publishProduct(brandToken = testBrandToken),
            testSetupHelper.publishProduct(brandToken = testBrandToken),
        )
        val brandProductOptions = listOf(
            testSetupHelper.createProductOption(productToken = brandProducts[0].token),
            testSetupHelper.createProductOption(productToken = brandProducts[1].token),
        )
        testProductToken = brandProducts[0].token
        testProductOptionToken = brandProductOptions[0].token
    }

    @Test
    fun `addOrIncrementCartItems logs cart changes`() {
        inalyticsServiceClient.clearCapturedEvents()

        // Make 2 increment calls. Both should log separate events with different containers.
        val incrementAmount = 2L
        val firstLoggingData = UpdateCartClientData(
            surface = Surface.BRAND_PAGE,
            surfaceVariant = null,
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIDE_CART,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
            surfaceViewId = "view-id-123",
            dataFetchIds = listOf("fetch-id-456"),
            dataFetchCandidateId = "candidate-id-789",
        )
        incrementCartItemQuantity(incrementAmount, firstLoggingData)

        val secondLoggingData = UpdateCartClientData(
            surface = Surface.SEARCH_PRODUCT_RESULTS,
            surfaceVariant = null,
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_UNKNOWN,
            ),
            surfaceViewId = "view-id-111",
            dataFetchIds = listOf("fetch-id-222"),
            dataFetchCandidateId = "candidate-id-333",
        )
        val secondResponse = incrementCartItemQuantity(incrementAmount, secondLoggingData)

        // Verify cart update succeeded and contains the expected items
        val expectedFinalQuantity = 4L
        val cartItem = secondResponse.updateCartResponse!!.getAllCartItems().single { it.productOptionToken == testProductOptionToken.id }
        assertThat(cartItem.quantity).isEqualTo(expectedFinalQuantity)

        // Verify that logging call was made. Events are not guaranteed to be in order.
        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).hasSize(2)

        // Check common fields for both events
        assertThat(capturedEvents).allSatisfy { event ->
            val customEventData = event?.eventModel?.cartItemUpdateEvent
            assertThat(customEventData).isNotNull()
            with(customEventData!!) {
                assertThat(cartItemToken).isEqualTo(cartItem.token)
                assertThat(productToken).isEqualTo(testProductToken.id)
                assertThat(productOptionToken).isEqualTo(testProductOptionToken.id)
            }
        }

        // Check fields that differ per event
        val firstEvent = capturedEvents.first { it.surface == firstLoggingData.surface }
        assertThat(firstEvent).isNotNull()
        val secondEvent = capturedEvents.first { it.surface == secondLoggingData.surface }
        assertThat(secondEvent).isNotNull()

        val actualToExpected = mapOf(
            firstEvent to firstLoggingData,
            secondEvent to secondLoggingData,
        )
        assertThat(actualToExpected).allSatisfy { event, expectedLoggingData ->
            assertThat(event.surfaceVariant).isEqualTo(expectedLoggingData.surfaceVariant)

            val customEventData = event.eventModel?.cartItemUpdateEvent
            assertThat(customEventData).isNotNull()
            with(customEventData!!) {
                assertThat(productContainerDefinition?.productSurfaceContainer).isEqualTo(expectedLoggingData.productContainerDefinition?.productSurfaceContainer)
                assertThat(productContainerDefinition?.productContainerVariant).isEqualTo(expectedLoggingData.productContainerDefinition?.productContainerVariant)
                assertThat(surfaceViewId).isEqualTo(expectedLoggingData.surfaceViewId)
                assertThat(dataFetchId).containsExactlyInAnyOrderElementsOf(expectedLoggingData.dataFetchIds)
                assertThat(dataFetchCandidateId).isEqualTo(expectedLoggingData.dataFetchCandidateId)
            }
        }

        assertThat(
            capturedEvents.map {
                it.eventModel?.cartItemUpdateEvent?.quantityInCart
            },
        ).containsExactlyInAnyOrder(incrementAmount, expectedFinalQuantity)
    }

    private fun incrementCartItemQuantity(incrementAmount: Long, loggingData: UpdateCartClientData): AddOrIncrementCartItemsResponse {
        return retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = testBrandToken.id,
                    productToken = testProductToken.id,
                    productOptionToken = testProductOptionToken.id,
                    quantityIncrease = incrementAmount,
                    dataFetchId = loggingData.dataFetchIds,
                    dataFetchCandidateId = loggingData.dataFetchCandidateId,
                    surfaceViewId = loggingData.surfaceViewId,
                    surface = loggingData.surface,
                    surfaceVariant = loggingData.surfaceVariant,
                    productContainerDefinition = loggingData.productContainerDefinition,
                ),
            ),
        )
    }
}
