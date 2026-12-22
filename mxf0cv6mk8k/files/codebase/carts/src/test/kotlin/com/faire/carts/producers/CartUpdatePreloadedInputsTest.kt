package com.faire.carts.producers

import com.faire.carts.UpdateRequestBrandCart
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.producers.CartUpdatePreloadedInputs.Input
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdatePreloadedInputsTest {
    private val brandToken = Token.generate<BRAND>()
    private val context = CartUpdateContext(
        cartRetailer = null,
        isForBrandInvoice = false,
        isForPurchaseOrder = false,
        bypassPreorderViewFilter = false,
    )
    private val cartItemsToModify = listOf(
        UpdateRequestCartItem(productOptionToken = Token.generate<PRODUCT_OPTION>(), quantity = 2),
    )
    private val brandCartsToModify = listOf(UpdateRequestBrandCart(brandToken = brandToken, savedForLater = false, requestedShipDate = null))
    private val requestedShipDates = mapOf(brandToken to 1_700_000_000_000L)
    private val preloadedInputs = CartUpdatePreloadedInputs(
        context = context,
        cartItemsToModify = cartItemsToModify,
        brandCartsToModify = brandCartsToModify,
        requestedShipDates = requestedShipDates,
        requestedPrepacks = CartUpdateRequestedPrepacks(prepackByToken = mapOf()),
        productData = CartUpdateProductData(productOptionTokenToProductOption = mapOf(), productTokenToProduct = mapOf()),
        customizationData = CartUpdateCustomizationData(productCustomizations = mapOf()),
        prepackData = CartUpdatePrepackData(prepacks = listOf(), enableOpenSizingForUnpublishedPrePacksByProductToken = mapOf()),
        brandTokens = CartUpdateBrandTokens(brandTokens = setOf(brandToken)),
        fulfilledByFaireStatuses = BrandFulfilledByFaireStatuses(statusByBrandToken = mapOf()),
        platformRestrictionsVerified = CartUpdatePlatformRestrictionsVerified,
        preorderRestrictionsVerified = CartUpdatePreorderRestrictionsVerified,
        prepackRatiosVerified = CartUpdatePrepackRatiosVerified,
        requiredCustomizationsVerified = CartUpdateRequiredCustomizationsVerified,
    )

    @Test
    fun `no input changed when the update matches what the inputs were loaded for`() {
        val changedInput = preloadedInputs.findChangedInput(
            context = context.copy(),
            cartItemsToModify = cartItemsToModify.map { it.copy() },
            brandCartsToModify = brandCartsToModify,
            requestedShipDates = requestedShipDates,
        )

        assertThat(changedInput).isNull()
    }

    @Test
    fun `reports the update context when it changed`() {
        val changedInput = preloadedInputs.findChangedInput(
            context = context.copy(isForPurchaseOrder = true),
            cartItemsToModify = cartItemsToModify,
            brandCartsToModify = brandCartsToModify,
            requestedShipDates = requestedShipDates,
        )

        assertThat(changedInput).isEqualTo(Input.CONTEXT)
    }

    @Test
    fun `reports the cart items when the resolved cart items changed`() {
        val changedInput = preloadedInputs.findChangedInput(
            context = context,
            cartItemsToModify = cartItemsToModify.map { it.copy(quantity = it.quantity + 1) },
            brandCartsToModify = brandCartsToModify,
            requestedShipDates = requestedShipDates,
        )

        assertThat(changedInput).isEqualTo(Input.CART_ITEMS)
    }

    @Test
    fun `reports the brand carts when they changed`() {
        val changedInput = preloadedInputs.findChangedInput(
            context = context,
            cartItemsToModify = cartItemsToModify,
            brandCartsToModify = brandCartsToModify.map { it.copy(savedForLater = true) },
            requestedShipDates = requestedShipDates,
        )

        assertThat(changedInput).isEqualTo(Input.BRAND_CARTS)
    }

    @Test
    fun `reports the requested ship dates when they changed`() {
        val changedInput = preloadedInputs.findChangedInput(
            context = context,
            cartItemsToModify = cartItemsToModify,
            brandCartsToModify = brandCartsToModify,
            requestedShipDates = mapOf(),
        )

        assertThat(changedInput).isEqualTo(Input.REQUESTED_SHIP_DATES)
    }

    @Test
    fun `reports the first changed input in check order when several changed`() {
        val changedInput = preloadedInputs.findChangedInput(
            context = context,
            cartItemsToModify = cartItemsToModify.map { it.copy(quantity = it.quantity + 1) },
            brandCartsToModify = brandCartsToModify.map { it.copy(savedForLater = true) },
            requestedShipDates = mapOf(),
        )

        assertThat(changedInput).isEqualTo(Input.CART_ITEMS)
    }
}
