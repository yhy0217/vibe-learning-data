package com.faire.carts.validators

import com.faire.address.Country
import com.faire.carts.OrderCartValidationParams
import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.metrics.CustomizationOrderValidationFailureMetric
import com.faire.carts.metrics.CustomizationOrderValidationFailureMetric.FailureReason
import com.faire.carts.metrics.CustomizationOrderValidationFailureMetric.Labels
import com.faire.carts.v2.CartProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.data.Order.FailureReason.CUSTOMIZATION_INACTIVE
import com.faire.proto.data.Order.FailureReason.REQUIRED_CUSTOMIZATION_MISSING
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.CART)
@ExtendWith(TestMetricsExtension::class)
internal class ProductCustomizationsOrderCartValidatorTest {
    private val validator = ProductCustomizationsOrderCartValidator(
        MissingRequiredCustomizationCartItemValidator(mockk<CartItemIssueBuilder>(relaxed = true)),
    )

    @Test
    fun `returns null for a brand invoice when a required customization is missing`() {
        val result = validator.validateCartItemsForOrder(
            validationParams(
                cartItems = setOf(
                    cartItemForCustomizationValidation(
                        requiredCustomizationTokens = listOf(Token.generate<PRODUCT_CUSTOMIZATION>()),
                    ),
                ),
                isForBrandInvoice = true,
            ),
        )

        assertThat(result).isNull()
        assertThatMetric(CustomizationOrderValidationFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `records no failure when every customization is active and answered`() {
        val result = validator.validateCartItemsForOrder(
            validationParams(cartItems = setOf(cartItemForCustomizationValidation()), isForBrandInvoice = false),
        )

        assertThat(result).isNull()
        assertThatMetric(CustomizationOrderValidationFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `returns REQUIRED_CUSTOMIZATION_MISSING when a required customization is missing and it is not a brand invoice`() {
        val brandToken = Token.generate<BRAND>()
        val result = validator.validateCartItemsForOrder(
            validationParams(
                cartItems = setOf(
                    cartItemForCustomizationValidation(
                        requiredCustomizationTokens = listOf(Token.generate<PRODUCT_CUSTOMIZATION>()),
                        brandToken = brandToken,
                    ),
                ),
                isForBrandInvoice = false,
            ),
        )

        with(result!!) {
            assertThat(failureReason).isEqualTo(REQUIRED_CUSTOMIZATION_MISSING)
            assertThat(failedBrandTokens).containsExactly(brandToken)
        }
        assertOnlyFailureRecorded(FailureReason.REQUIRED_CUSTOMIZATION_MISSING, isBrandInvoice = false)
    }

    @Test
    fun `returns CUSTOMIZATION_INACTIVE for a brand invoice when an applied customization is inactive`() {
        val brandToken = Token.generate<BRAND>()
        val result = validator.validateCartItemsForOrder(
            validationParams(
                cartItems = setOf(
                    cartItemForCustomizationValidation(
                        brandToken = brandToken,
                        appliedCustomizations = listOf(inactiveCustomization(brandToken)),
                    ),
                ),
                isForBrandInvoice = true,
            ),
        )

        with(result!!) {
            assertThat(failureReason).isEqualTo(CUSTOMIZATION_INACTIVE)
            assertThat(failedBrandTokens).containsExactly(brandToken)
        }
        assertOnlyFailureRecorded(FailureReason.CUSTOMIZATION_INACTIVE, isBrandInvoice = true)
    }

    @Test
    fun `returns CUSTOMIZATION_INACTIVE when an applied customization is inactive and it is not a brand invoice`() {
        val brandToken = Token.generate<BRAND>()
        val result = validator.validateCartItemsForOrder(
            validationParams(
                cartItems = setOf(
                    cartItemForCustomizationValidation(
                        brandToken = brandToken,
                        appliedCustomizations = listOf(inactiveCustomization(brandToken)),
                    ),
                ),
                isForBrandInvoice = false,
            ),
        )

        with(result!!) {
            assertThat(failureReason).isEqualTo(CUSTOMIZATION_INACTIVE)
            assertThat(failedBrandTokens).containsExactly(brandToken)
        }
        assertOnlyFailureRecorded(FailureReason.CUSTOMIZATION_INACTIVE, isBrandInvoice = false)
    }

    private fun assertOnlyFailureRecorded(failureReason: FailureReason, isBrandInvoice: Boolean) {
        assertThatMetric(CustomizationOrderValidationFailureMetric)
            .withLabels(
                Labels.FAILURE_REASON withValue failureReason,
                Labels.IS_BRAND_INVOICE withValue isBrandInvoice,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun inactiveCustomization(brandToken: Token<BRAND>): CartProductCustomization {
        return CartProductCustomization(
            brandToken = brandToken,
            token = Token.generate<PRODUCT_CUSTOMIZATION>(),
            minOrderQuantity = 1L,
            additionalCharges = listOf(),
            active = false,
            productToken = Token.generate<PRODUCT>(),
        )
    }

    private fun validationParams(
        cartItems: Set<CartItemForValidation>,
        isForBrandInvoice: Boolean,
    ): OrderCartValidationParams {
        return OrderCartValidationParams(
            cartItems = cartItems,
            retailer = null,
            isForPurchaseOrder = false,
            isForBrandInvoice = isForBrandInvoice,
        )
    }

    private fun cartItemForCustomizationValidation(
        requiredCustomizationTokens: List<Token<PRODUCT_CUSTOMIZATION>> = listOf(),
        appliedCustomizations: List<CartProductCustomization> = listOf(),
        brandToken: Token<BRAND> = Token.generate<BRAND>(),
    ): CartItemForValidation {
        val cartItemToken = Token.generate<CART_ITEM>()
        val productToken = Token.generate<PRODUCT>()
        return CartItemForValidation(
            token = cartItemToken,
            version = 1L,
            cartToken = Token.generate<CART>(),
            brandToken = brandToken,
            brandCartToken = Token.generate<BRAND_CART>(),
            retailerToken = null,
            brandIsActive = true,
            brandShipsFromCountry = Country.USA,
            product = ProductForValidation(
                token = productToken,
                name = "product",
                isForSale = true,
                isSalesPaused = false,
                isOpenSizing = false,
                allowSalesWhenOutOfStock = false,
                unitMultiplier = 1L,
                requiredCustomizationTokens = requiredCustomizationTokens,
                taxonomyTypeToken = null,
                taxonomyTypeName = null,
                minOrderQuantity = 1L,
                perStyleMinOrderQuantity = 1L,
                testerPrices = listOf(),
                merchandisingType = null,
            ),
            productOption = ProductOptionForValidation(
                token = Token.generate<PRODUCT_OPTION>(),
                brandToken = brandToken,
                isForSale = true,
                isSalesPaused = false,
                isPreorder = false,
                availableUnits = 5L,
                hasTesters = false,
                prices = listOf(),
                styleKey = null,
            ),
            productCollectionToken = null,
            isPartOfCollection = false,
            isPrePack = false,
            quantity = 1L,
            includesTester = false,
            testerPriceCents = null,
            customizations = listOf(),
            appliedCustomizations = appliedCustomizations,
            answeredCustomizationContentHashes = mapOf(),
            singleItemPrice = moneyOf(100, USD),
            savedForLater = false,
            hasPositiveQuantity = true,
            staleEntityToken = cartItemToken,
            staleEntityVersion = 1L,
        )
    }
}
