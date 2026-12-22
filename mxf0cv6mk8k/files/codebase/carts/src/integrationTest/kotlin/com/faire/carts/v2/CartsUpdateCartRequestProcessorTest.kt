package com.faire.carts.v2

import com.faire.api.isBadRequest
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.metrics.CartUpdatePreloadedInputsMetric
import com.faire.carts.metrics.CartUpdatePreloadedInputsMetric.Result
import com.faire.carts.persistence.CartQueries
import com.faire.carts.producers.BrandFulfilledByFaireStatusProducer
import com.faire.carts.producers.CartUpdateBrandTokensProducer
import com.faire.carts.producers.CartUpdateContext
import com.faire.carts.producers.CartUpdateCustomizationDataProducer
import com.faire.carts.producers.CartUpdatePlatformRestrictionsVerified
import com.faire.carts.producers.CartUpdatePreloadedInputs
import com.faire.carts.producers.CartUpdatePreloadedInputs.Input
import com.faire.carts.producers.CartUpdatePreorderRestrictionsVerified
import com.faire.carts.producers.CartUpdatePrepackDataProducer
import com.faire.carts.producers.CartUpdatePrepackRatiosVerified
import com.faire.carts.producers.CartUpdateProductDataProducer
import com.faire.carts.producers.CartUpdateRequestedPrepacksProducer
import com.faire.carts.producers.CartUpdateRequiredCustomizationsVerified
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.ProductCustomization
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsUpdateCartRequestProcessorTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var processor: CartsUpdateCartRequestProcessor

    @Inject
    private lateinit var cartUpdateItemsResolver: CartUpdateItemsResolver

    @Inject
    private lateinit var requestedPrepacksProducer: CartUpdateRequestedPrepacksProducer

    @Inject
    private lateinit var productDataProducer: CartUpdateProductDataProducer

    @Inject
    private lateinit var customizationDataProducer: CartUpdateCustomizationDataProducer

    @Inject
    private lateinit var prepackDataProducer: CartUpdatePrepackDataProducer

    @Inject
    private lateinit var brandTokensProducer: CartUpdateBrandTokensProducer

    @Inject
    private lateinit var fulfilledByFaireStatusProducer: BrandFulfilledByFaireStatusProducer

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        product = productBuilderProvider.get()
            .addProductCustomization(ProductCustomization(required = true))
            .build(testSetupHelper.createBrand())
    }

    @Test
    fun `uses matching preloaded inputs instead of loading and checking them again, and counts the reuse`() {
        val cartItemsForUpdate = listOf(product.toCartItemForUpdate(quantity = 2L))
        val preloadedInputs = preloadInputsWithoutChecks(cartItemsForUpdate)

        updateCart(cartItemsForUpdate, preloadedInputs)

        assertThat(retailerUser.getCart().getSingleCartItem().quantity).isEqualTo(2L)
        MetricAssert.assertThatMetric(CartUpdatePreloadedInputsMetric)
            .withLabels(CartUpdatePreloadedInputsMetric.Labels.RESULT withValue Result.REUSED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `loads and checks the inputs again when the update does not match the preloaded inputs, and counts the reload`() {
        val preloadedInputs = preloadInputsWithoutChecks(listOf(product.toCartItemForUpdate(quantity = 2L)))

        assertThatThrownBy { updateCart(listOf(product.toCartItemForUpdate(quantity = 3L)), preloadedInputs) }
            .isBadRequest(
                "Customization for ${product.name} is missing. " +
                    "Please include customization instructions to add this product to your cart.",
            )
        MetricAssert.assertThatMetric(CartUpdatePreloadedInputsMetric)
            .withLabels(
                CartUpdatePreloadedInputsMetric.Labels.RESULT withValue Result.RELOADED,
                CartUpdatePreloadedInputsMetric.Labels.CHANGED_INPUT withValue Input.CART_ITEMS,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun preloadInputsWithoutChecks(cartItemsForUpdate: List<CartItemForUpdate>): CartUpdatePreloadedInputs {
        val requestedPrepacks = requestedPrepacksProducer.produces(cartItemsForUpdate)
        val (context, cartItemsToModify) = retailerUser.inSession {
            transactor.callPrimaryReadOnly { session ->
                val dbCart = CartQueries.findByToken(session, retailerUser.cartToken)
                val context = CartUpdateContext(
                    cartRetailer = dbCart.retailer?.toCartRetailer(),
                    isForBrandInvoice = false,
                    isForPurchaseOrder = dbCart.isForPurchaseOrder,
                    bypassPreorderViewFilter = false,
                )
                context to cartUpdateItemsResolver.resolve(session, dbCart, cartItemsForUpdate, requestedPrepacks)
            }
        }
        val productData = productDataProducer.produces(LocaleKey.ENGLISH, cartItemsToModify)
        val brandTokens = brandTokensProducer.produces(
            productData = productData,
            requestedShipDates = mapOf(),
            brandCartsToModify = listOf(),
        )
        return CartUpdatePreloadedInputs(
            context = context,
            cartItemsToModify = cartItemsToModify,
            brandCartsToModify = listOf(),
            requestedShipDates = mapOf(),
            requestedPrepacks = requestedPrepacks,
            productData = productData,
            customizationData = customizationDataProducer.produces(cartItemsToModify),
            prepackData = prepackDataProducer.produces(context, cartItemsToModify, productData),
            brandTokens = brandTokens,
            fulfilledByFaireStatuses = fulfilledByFaireStatusProducer.produces(brandTokens),
            platformRestrictionsVerified = CartUpdatePlatformRestrictionsVerified,
            preorderRestrictionsVerified = CartUpdatePreorderRestrictionsVerified,
            prepackRatiosVerified = CartUpdatePrepackRatiosVerified,
            requiredCustomizationsVerified = CartUpdateRequiredCustomizationsVerified,
        )
    }

    private fun updateCart(cartItemsForUpdate: List<CartItemForUpdate>, preloadedInputs: CartUpdatePreloadedInputs) {
        retailerUser.inSession {
            transactor.callPrimary { session ->
                processor.processUpdateCartsRequest(
                    session = session,
                    cartToken = retailerUser.cartToken,
                    cartItemsForUpdate = cartItemsForUpdate,
                    brandCartsForUpdate = listOf(),
                    currencyUnit = CurrencyUnit.USD,
                    prefetchedImageOwners = mapOf(),
                    preloadedInputs = preloadedInputs,
                )
            }
        }
    }
}
