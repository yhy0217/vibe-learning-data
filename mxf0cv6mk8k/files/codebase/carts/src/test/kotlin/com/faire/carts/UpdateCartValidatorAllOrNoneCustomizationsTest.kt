package com.faire.carts

import com.faire.api.isBadRequest
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.Client
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.CustomizationTypeLabel
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.FailureReason
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.Labels
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.Outcome
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RequestInformation
import com.faire.localization.StringTranslator
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.CART)
@ExtendWith(TestMetricsExtension::class)
internal class UpdateCartValidatorAllOrNoneCustomizationsTest {
    private val requestInformation = mockk<RequestInformation> {
        every { isRetailerMobileApp } returns false
        every { isIosApp } returns false
        every { isAndroidApp } returns false
        every { isWeb } returns true
    }

    private val stringTranslator = mockk<StringTranslator>(relaxed = true)

    private val validator = UpdateCartValidator(
        stringTranslator = stringTranslator,
        wireAdapter = mockk(),
        freeDisplayCartItemsBulkValidator = mockk(),
        cartItemIssuesService = mockk(),
        cartItemGroupKeyFactory = mockk(),
        actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
            every { getIfInScope() } returns requestInformation
        },
        customizationClientSupportResolver = mockk(),
        invariantFactory = mockk<Invariant.Factory> {
            every { create(any<Logger>()) } answers { Invariant.createStandalone(firstArg()) }
        },
    )

    @Test
    fun `rejects a cart line that answers only some of the product's optional customizations`() {
        val (product, option, customizations) = buildProductWithOptionalTextCustomizations(count = 3)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(buildTextAnswer(customizations[1], CUSTOMIZATION_ANSWER)),
        )
        stubIncompleteCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest(INCOMPLETE_CUSTOMIZATION_MESSAGE)
        assertOnlyIncompleteCustomizationRecorded()
    }

    @Test
    fun `accepts a cart line that answers none of the product's optional customizations`() {
        val (product, option, customizations) = buildProductWithOptionalTextCustomizations(count = 3)
        val cartItemWithNoRows = buildUpdateRequestCartItem(productOptionToken = option.token, customizations = listOf())
        val cartItemWithBlankRows = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = customizations.map { buildTextAnswer(it, "") },
        )

        assertThatCode {
            validator.validateRequiredCustomizations(
                products = listOf(product),
                cartItems = listOf(cartItemWithNoRows, cartItemWithBlankRows),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts a cart line that answers all of the product's optional customizations`() {
        val (product, option, customizations) = buildProductWithOptionalTextCustomizations(count = 3)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = customizations.map { buildTextAnswer(it, CUSTOMIZATION_ANSWER) },
        )

        assertThatCode {
            validator.validateRequiredCustomizations(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `counts a LIST choice and an IMAGE file as customization answers`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val listCustomization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.LIST,
            activeAllowedValueTokens = setOf(allowedValueToken),
        )
        val imageCustomization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.IMAGE,
        )
        val productWithCustomizations = product.copy(customizations = listOf(listCustomization, imageCustomization))
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = listCustomization.token.id,
                    type = CustomizationType.LIST,
                    allowedValueToken = allowedValueToken.id,
                ),
                ItemCustomization(
                    productCustomizationToken = imageCustomization.token.id,
                    type = CustomizationType.IMAGE,
                    fileToken = Token.generate<IMAGE>().id,
                ),
            ),
        )

        assertThatCode {
            validator.validateRequiredCustomizations(
                products = listOf(productWithCustomizations),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.doesNotThrowAnyException()
    }

    @ParameterizedTest
    @EnumSource(PartialAnswer::class)
    fun `rejects a cart line with a partial customization answer`(partialAnswer: PartialAnswer) {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customizations = partialAnswer.types.map { type ->
            buildCartProductCustomization(
                productToken = product.token,
                type = type,
                activeAllowedValueTokens = setOf(Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>())
                    .takeIf { type == CustomizationType.LIST },
            )
        }
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = partialAnswer.answers(customizations),
        )
        stubIncompleteCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(product.copy(customizations = customizations)),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest(INCOMPLETE_CUSTOMIZATION_MESSAGE)
    }

    @Test
    fun `ignores inactive customizations when checking that customizations are all answered`() {
        val (product, option, customizations) = buildProductWithOptionalTextCustomizations(count = 2)
        val inactiveCustomization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.TEXT,
            active = false,
        )
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = customizations.map { buildTextAnswer(it, CUSTOMIZATION_ANSWER) },
        )

        assertThatCode {
            validator.validateRequiredCustomizations(
                products = listOf(product.copy(customizations = customizations + inactiveCustomization)),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `reports missing required customization before incomplete when required field has no answer`() {
        val (product, option, otherCustomizations) = buildProductWithOptionalTextCustomizations(count = 2)
        val requiredCustomization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.TEXT,
            required = true,
        )
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(buildTextAnswer(otherCustomizations[0], CUSTOMIZATION_ANSWER)),
        )
        every {
            stringTranslator.get("cart.errors.missing_required_customization", product.name)
        } returns MISSING_REQUIRED_CUSTOMIZATION_MESSAGE

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(product.copy(customizations = listOf(requiredCustomization) + otherCustomizations)),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest(MISSING_REQUIRED_CUSTOMIZATION_MESSAGE)
    }

    @Test
    fun `rejects a cart line that answers only the required first customization`() {
        val (product, option, otherCustomizations) = buildProductWithOptionalTextCustomizations(count = 2)
        val requiredCustomization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.TEXT,
            required = true,
        )
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(buildTextAnswer(requiredCustomization, CUSTOMIZATION_ANSWER)),
        )
        stubIncompleteCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(product.copy(customizations = listOf(requiredCustomization) + otherCustomizations)),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest(INCOMPLETE_CUSTOMIZATION_MESSAGE)
        assertOnlyIncompleteCustomizationRecorded()
    }

    @Test
    fun `accepts a cart line that answers the required first customization and every other customization`() {
        val (product, option, otherCustomizations) = buildProductWithOptionalTextCustomizations(count = 2)
        val requiredCustomization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.TEXT,
            required = true,
        )
        val allCustomizations = listOf(requiredCustomization) + otherCustomizations
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = allCustomizations.map { buildTextAnswer(it, CUSTOMIZATION_ANSWER) },
        )

        assertThatCode {
            validator.validateRequiredCustomizations(
                products = listOf(product.copy(customizations = allCustomizations)),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.doesNotThrowAnyException()
    }

    private fun buildProductWithOptionalTextCustomizations(
        count: Int,
    ): Triple<CartProductForCartUpdate, CartProductOptionForCartUpdate, List<CartProductCustomization>> {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customizations = List(count) {
            buildCartProductCustomization(productToken = product.token, type = CustomizationType.TEXT)
        }
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        return Triple(product.copy(customizations = customizations), option, customizations)
    }

    private fun stubIncompleteCustomizationMessage(product: CartProductForCartUpdate) {
        every {
            stringTranslator.get("cart.errors.incomplete_customization", product.name)
        } returns INCOMPLETE_CUSTOMIZATION_MESSAGE
    }

    private fun assertOnlyIncompleteCustomizationRecorded() {
        assertThatMetric(CustomizationCartWriteValidationMetric)
            .withLabels(
                Labels.OUTCOME withValue Outcome.REJECTED,
                Labels.FAILURE_REASON withValue FailureReason.INCOMPLETE_CUSTOMIZATION,
                Labels.CUSTOMIZATION_TYPE withValue CustomizationTypeLabel.TEXT,
                Labels.CLIENT withValue Client.WEB,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }
    internal enum class PartialAnswer(val types: List<CustomizationType>) {
        BLANK_TEXT(listOf(CustomizationType.TEXT, CustomizationType.TEXT)) {
            override fun answers(customizations: List<CartProductCustomization>): List<ItemCustomization> = listOf(
                buildTextAnswer(customizations[0], CUSTOMIZATION_ANSWER),
                buildTextAnswer(customizations[1], " "),
            )
        },
        BLANK_TEXT_WITH_ALLOWED_VALUE_TOKEN(listOf(CustomizationType.TEXT, CustomizationType.TEXT)) {
            override fun answers(customizations: List<CartProductCustomization>): List<ItemCustomization> = listOf(
                buildTextAnswer(customizations[0], CUSTOMIZATION_ANSWER),
                buildTextAnswer(customizations[1], "").copy(
                    allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>().id,
                ),
            )
        },
        LIST_ONLY(listOf(CustomizationType.LIST, CustomizationType.TEXT)) {
            override fun answers(customizations: List<CartProductCustomization>): List<ItemCustomization> = listOf(
                ItemCustomization(
                    productCustomizationToken = customizations[0].token.id,
                    type = CustomizationType.LIST,
                    allowedValueToken = customizations[0].activeAllowedValueTokens.orEmpty().first().id,
                ),
            )
        },
        IMAGE_ONLY(listOf(CustomizationType.IMAGE, CustomizationType.TEXT)) {
            override fun answers(customizations: List<CartProductCustomization>): List<ItemCustomization> = listOf(
                ItemCustomization(
                    productCustomizationToken = customizations[0].token.id,
                    type = CustomizationType.IMAGE,
                    fileToken = Token.generate<IMAGE>().id,
                ),
            )
        },
        ;

        abstract fun answers(customizations: List<CartProductCustomization>): List<ItemCustomization>
    }
}

private fun buildTextAnswer(
    customization: CartProductCustomization,
    value: String,
): ItemCustomization = ItemCustomization(
    productCustomizationToken = customization.token.id,
    type = CustomizationType.TEXT,
    value_ = value,
)

private const val CUSTOMIZATION_ANSWER = "Ada"

private const val INCOMPLETE_CUSTOMIZATION_MESSAGE = "incomplete customization"

private const val MISSING_REQUIRED_CUSTOMIZATION_MESSAGE = "missing required customization"
