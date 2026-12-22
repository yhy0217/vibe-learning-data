package com.faire.carts

import com.faire.api.NotFoundException
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.Client
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.CustomizationTypeLabel
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.FailureReason
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.Labels
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.Outcome
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.validators.ImageCustomizationOwnership
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.invariant.InvariantObservationMetric
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.localization.StringTranslator
import com.faire.product.CustomizationClientSupportResolver
import com.faire.product.CustomizationFieldsSettings.FULL_CUSTOMIZATIONS_MIN_ANDROID_RETAILER_APP_VERSION
import com.faire.product.CustomizationFieldsSettings.FULL_CUSTOMIZATIONS_MIN_IOS_RETAILER_APP_VERSION
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.Version
import com.faire.settings.Settings
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.CART)
@ExtendWith(TestMetricsExtension::class)
internal class UpdateCartValidatorTest {
    private val requestInformation = mockk<RequestInformation> {
        every { isRetailerMobileApp } returns false
        every { isIosApp } returns false
        every { isAndroidApp } returns false
        every { isWeb } returns true
        every { isIosRetailerApp } returns false
        every { isAndroidRetailerApp } returns false
        every { appVersion } returns null
        every { isAppVersionAtLeast(any<Version>()) } answers { callOriginal() }
    }
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }

    private val stringTranslator = mockk<StringTranslator>(relaxed = true)

    private val settings = mockk<Settings> {
        every { get(FULL_CUSTOMIZATIONS_MIN_IOS_RETAILER_APP_VERSION) } returns MIN_IOS_VERSION
        every { get(FULL_CUSTOMIZATIONS_MIN_ANDROID_RETAILER_APP_VERSION) } returns MIN_ANDROID_VERSION
    }

    private val invariantFactory = mockk<Invariant.Factory> {
        every { create(any<Logger>()) } answers { Invariant.createStandalone(firstArg()) }
    }

    private val validator = UpdateCartValidator(
        stringTranslator = stringTranslator,
        wireAdapter = mockk(),
        freeDisplayCartItemsBulkValidator = mockk(),
        cartItemIssuesService = mockk(),
        cartItemGroupKeyFactory = mockk(),
        actionScopedRequestInformation = actionScopedRequestInformation,
        customizationClientSupportResolver = Guice.createInjector(
            object : KAbstractModule() {
                override fun configure() {
                    bind<Settings>().toInstance(settings)
                    bindTypeLiteral<ActionScopedOptional<RequestInformation>>()
                        .toInstance(actionScopedRequestInformation)
                    bind<SessionDataProvider>().toInstance(mockk { every { get() } returns null })
                }
            },
        ).getInstance(CustomizationClientSupportResolver::class.java),
        invariantFactory = invariantFactory,
    )

    @Test
    fun `add to cart rejected for a mobile retailer app when the product has an unsupported customization`() {
        every { requestInformation.isRetailerMobileApp } returns true
        every { requestInformation.isIosApp } returns true
        every { requestInformation.isWeb } returns false
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )

        val cartItem = buildAddedCartItem(product.token)

        stubUnsupportedCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.isBadRequest(UNSUPPORTED_CUSTOMIZATION_MESSAGE)
        assertOnlyCustomizationValidationRecorded(
            FailureReason.UNSUPPORTED_BY_CLIENT,
            CustomizationTypeLabel.LIST,
            Client.IOS,
        )
    }

    @Test
    fun `add to cart allowed for a mobile retailer app when the product has a single text customization`() {
        every { requestInformation.isRetailerMobileApp } returns true
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.TEXT)),
        )

        val cartItem = buildAddedCartItem(product.token)

        assertThatCode {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `add to cart allowed for a mobile retailer app when the product has a single customization with no type`() {
        every { requestInformation.isRetailerMobileApp } returns true
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = null)),
        )

        val cartItem = buildAddedCartItem(product.token)

        assertThatCode {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `add to cart allowed for web when the product has an unsupported customization`() {
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )

        val cartItem = buildAddedCartItem(product.token)

        assertThatCode {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.doesNotThrowAnyException()
    }

    @ParameterizedTest
    @EnumSource(value = CustomizationType::class, names = ["LIST", "IMAGE"])
    fun `add to cart allowed for an ios retailer app at the minimum full customizations version`(
        type: CustomizationType,
    ) {
        onRetailerApp(isIos = true, appVersion = "26.40.0")
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = type)),
        )

        val cartItem = buildAddedCartItem(product.token)

        assertThatCode {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `add to cart allowed for an android retailer app above the android minimum full customizations version`() {
        onRetailerApp(isIos = false, appVersion = "26.42.1")
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.IMAGE)),
        )

        val cartItem = buildAddedCartItem(product.token)

        assertThatCode {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `add to cart rejected for an ios retailer app below the minimum full customizations version`() {
        onRetailerApp(isIos = true, appVersion = "26.39.9")
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )

        val cartItem = buildAddedCartItem(product.token)

        stubUnsupportedCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.isBadRequest(UNSUPPORTED_CUSTOMIZATION_MESSAGE)
    }

    @Test
    fun `add to cart rejected for an android retailer app that meets only the ios minimum version`() {
        onRetailerApp(isIos = false, appVersion = "26.40.0")
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )

        val cartItem = buildAddedCartItem(product.token)

        stubUnsupportedCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.isBadRequest(UNSUPPORTED_CUSTOMIZATION_MESSAGE)
    }

    @Test
    fun `add to cart rejected for a retailer app that sends no app version`() {
        onRetailerApp(isIos = true, appVersion = null)
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )

        val cartItem = buildAddedCartItem(product.token)

        stubUnsupportedCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.isBadRequest(UNSUPPORTED_CUSTOMIZATION_MESSAGE)
    }

    @Test
    fun `an existing cart line is left alone when the product has an unsupported customization`() {
        every { requestInformation.isRetailerMobileApp } returns true
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )
        val existingLine = buildAddedCartItem(product.token).copy(
            token = Token.generate(),
            customizations = listOf(buildAnsweredItemCustomization()),
        )

        assertThatCode {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(existingLine),
                productOptionTokenToProductOptions = productOptionsFor(product.token, existingLine),
                existingPositiveQuantityItemKeys = setOf(existingLine.getCartItemKey()),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `add to cart rejected when an existing line token is sent alongside a new customization`() {
        every { requestInformation.isRetailerMobileApp } returns true
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )
        val relinedItem = buildAddedCartItem(product.token).copy(
            token = Token.generate(),
            customizations = listOf(buildAnsweredItemCustomization(token = null)),
        )

        stubUnsupportedCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(relinedItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, relinedItem),
                existingPositiveQuantityItemKeys = setOf(relinedItem.getCartItemKey()),
            )
        }.isBadRequest(UNSUPPORTED_CUSTOMIZATION_MESSAGE)
    }

    @Test
    fun `add to cart rejected when the request names only the product option`() {
        every { requestInformation.isRetailerMobileApp } returns true
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )
        val cartItem = buildAddedCartItem(product.token).copy(productToken = null)

        stubUnsupportedCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, cartItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.isBadRequest(UNSUPPORTED_CUSTOMIZATION_MESSAGE)
    }

    @Test
    fun `add to cart allowed when the line is only having its quantity reduced to zero`() {
        every { requestInformation.isRetailerMobileApp } returns true
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )
        val removedLine = buildAddedCartItem(product.token).copy(quantity = 0L)

        assertThatCode {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(removedLine),
                productOptionTokenToProductOptions = productOptionsFor(product.token, removedLine),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `add to cart rejected when a line token is sent for a key not among the cart's positive-quantity lines`() {
        every { requestInformation.isRetailerMobileApp } returns true
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )
        val forgedItem = buildAddedCartItem(product.token).copy(token = Token.generate())

        stubUnsupportedCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(forgedItem),
                productOptionTokenToProductOptions = productOptionsFor(product.token, forgedItem),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.isBadRequest(UNSUPPORTED_CUSTOMIZATION_MESSAGE)
    }

    @Test
    fun `add to cart rejected when an answered customization is sent for a key not among the cart's positive-quantity lines`() {
        every { requestInformation.isRetailerMobileApp } returns true
        val product = buildCartProduct(
            lifecycleState = PUBLISHED,
            customizations = listOf(buildCartProductCustomization(type = CustomizationType.LIST)),
        )
        val reAddedLine = buildAddedCartItem(product.token).copy(
            token = Token.generate(),
            customizations = listOf(buildAnsweredItemCustomization()),
        )

        stubUnsupportedCustomizationMessage(product)

        assertThatThrownBy {
            validator.validateCustomizationTypesSupportedByClient(
                products = listOf(product),
                cartItems = listOf(reAddedLine),
                productOptionTokenToProductOptions = productOptionsFor(product.token, reAddedLine),
                existingPositiveQuantityItemKeys = setOf(),
            )
        }.isBadRequest(UNSUPPORTED_CUSTOMIZATION_MESSAGE)
    }

    @ParameterizedTest
    @MethodSource("rejectionCases")
    fun `add to cart rejected for draft and unpublished products and options`(
        productState: LifecycleState,
        optionState: LifecycleState,
        rejectedToken: RejectedToken,
    ) {
        val product = buildCartProduct(lifecycleState = productState)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = optionState)
        val expectedRejectedToken = when (rejectedToken) {
            RejectedToken.PRODUCT -> product.token.id
            RejectedToken.OPTION -> option.token.id
        }

        assertThatThrownBy {
            validator.validateProductIsAvailableToRetailers(product, option)
        }.isNotFound()
            .isInstanceOfSatisfying(NotFoundException::class.java) { exception ->
                with(exception) {
                    assertThat(error.entityToken).isEqualTo(expectedRejectedToken)
                    assertThat(message).isNull()
                }
            }
    }

    @Test
    fun `add to cart not rejected when both product and option are PUBLISHED`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)

        assertThatCode {
            validator.validateProductIsAvailableToRetailers(product, option)
        }.doesNotThrowAnyException()
    }

    @Test
    // TODO(FD-345359): remove once lifecycleState is backfilled and made non-nullable.
    fun `add to cart not rejected when both product and option lifecycleStates are null`() {
        val product = buildCartProduct(lifecycleState = null)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = null)

        assertThatCode {
            validator.validateProductIsAvailableToRetailers(product, option)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `allowUnpublished does not reject UNPUBLISHED product or option`() {
        val product = buildCartProduct(lifecycleState = UNPUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = UNPUBLISHED)

        assertThatCode {
            validator.validateProductIsAvailableToRetailers(product, option, allowUnpublished = true)
        }.doesNotThrowAnyException()
    }

    @ParameterizedTest
    @MethodSource("draftRejectionCasesWithUnpublishedAllowed")
    fun `allowUnpublished still rejects DRAFT product or option`(
        productState: LifecycleState,
        optionState: LifecycleState,
        rejectedToken: RejectedToken,
    ) {
        val product = buildCartProduct(lifecycleState = productState)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = optionState)
        val expectedRejectedToken = when (rejectedToken) {
            RejectedToken.PRODUCT -> product.token.id
            RejectedToken.OPTION -> option.token.id
        }

        assertThatThrownBy {
            validator.validateProductIsAvailableToRetailers(product, option, allowUnpublished = true)
        }.isNotFound()
            .isInstanceOfSatisfying(NotFoundException::class.java) { exception ->
                with(exception) {
                    assertThat(error.entityToken).isEqualTo(expectedRejectedToken)
                    assertThat(message).isNull()
                }
            }
    }

    @Test
    fun `rejects a TEXT answer longer than the configured limit`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.TEXT,
            retailerInputMaxChars = 5L,
        )
        val productWithCustomization = product.copy(customizations = listOf(customization))
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = CustomizationType.TEXT,
                    value_ = "too long",
                ),
            ),
        )
        every {
            stringTranslator.get("cart.errors.customization_text_too_long", product.name, 5L)
        } returns "too long"

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(productWithCustomization),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest("too long")
        assertOnlyCustomizationValidationRecorded(FailureReason.TEXT_TOO_LONG, CustomizationTypeLabel.TEXT)
    }

    @Test
    fun `rejects a LIST answer that isn't one of the active allowed values`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val activeAllowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val customization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.LIST,
            activeAllowedValueTokens = setOf(activeAllowedValueToken),
        )
        val productWithCustomization = product.copy(customizations = listOf(customization))
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = CustomizationType.LIST,
                    allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>().id,
                ),
            ),
        )
        every {
            stringTranslator.get("cart.errors.customization_invalid_allowed_value", product.name)
        } returns "invalid value"

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(productWithCustomization),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest("invalid value")
        assertOnlyCustomizationValidationRecorded(FailureReason.INVALID_ALLOWED_VALUE, CustomizationTypeLabel.LIST)
    }

    @Test
    fun `rejects an IMAGE answer with no file`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customization = buildCartProductCustomization(productToken = product.token, type = CustomizationType.IMAGE)
        val productWithCustomization = product.copy(customizations = listOf(customization))
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = CustomizationType.IMAGE,
                ),
            ),
        )
        every {
            stringTranslator.get("cart.errors.customization_missing_file", product.name)
        } returns "missing file"

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(productWithCustomization),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest("missing file")
        assertOnlyCustomizationValidationRecorded(FailureReason.MISSING_FILE, CustomizationTypeLabel.IMAGE)
    }

    @Test
    fun `rejects a file the retailer doesn't own, even on an item being removed`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(ItemCustomization(fileToken = Token.generate<IMAGE>().id)),
        ).copy(quantity = 0L)
        every {
            stringTranslator.get("cart.errors.customization_missing_file", product.name)
        } returns "missing file"

        assertThatThrownBy {
            validator.validateImageCustomizationOwnership(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
                customizationValuesValidated = true,
                ownership = ImageCustomizationOwnership(
                    savedFileTokenByCustomizationToken = mapOf(),
                    retailerOwnedImageTokens = setOf(Token.generate<IMAGE>()),
                    brandTokensByImageToken = mapOf(),
                    retailerToken = null,
                    ownerUserTokenByUnsavedImageToken = mapOf(),
                ),
            )
        }.isBadRequest("missing file")
        assertOnlyCustomizationValidationRecorded(FailureReason.FILE_NOT_OWNED, CustomizationTypeLabel.UNKNOWN)
    }

    @Test
    fun `accepts a file already saved on that customization, even if no one owns it now`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val savedFileToken = Token.generate<IMAGE>()
        val customizationToken = Token.generate<ITEM_CUSTOMIZATION>()
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(ItemCustomization(token = customizationToken.id, fileToken = savedFileToken.id)),
        ).copy(quantity = 0L)

        assertThatCode {
            validator.validateImageCustomizationOwnership(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
                customizationValuesValidated = true,
                ownership = ImageCustomizationOwnership(
                    savedFileTokenByCustomizationToken = mapOf(customizationToken to savedFileToken),
                    retailerOwnedImageTokens = setOf(),
                    brandTokensByImageToken = mapOf(),
                    retailerToken = null,
                    ownerUserTokenByUnsavedImageToken = mapOf(),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects a saved file reused on a different customization`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val savedFileToken = Token.generate<IMAGE>()
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(ItemCustomization(fileToken = savedFileToken.id)),
        )
        every {
            stringTranslator.get("cart.errors.customization_missing_file", product.name)
        } returns "missing file"

        assertThatThrownBy {
            validator.validateImageCustomizationOwnership(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
                customizationValuesValidated = true,
                ownership = ImageCustomizationOwnership(
                    savedFileTokenByCustomizationToken = mapOf(Token.generate<ITEM_CUSTOMIZATION>() to savedFileToken),
                    retailerOwnedImageTokens = setOf(),
                    brandTokensByImageToken = mapOf(),
                    retailerToken = null,
                    ownerUserTokenByUnsavedImageToken = mapOf(),
                ),
            )
        }.isBadRequest("missing file")
    }

    @Test
    fun `rejects a file token that isn't an image token`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(ItemCustomization(fileToken = "not-a-token")),
        )
        every {
            stringTranslator.get("cart.errors.customization_missing_file", product.name)
        } returns "missing file"

        assertThatThrownBy {
            validator.validateImageCustomizationOwnership(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
                customizationValuesValidated = true,
                ownership = ImageCustomizationOwnership(mapOf(), setOf(), mapOf(), null, mapOf()),
            )
        }.isBadRequest("missing file")
    }

    @Test
    fun `accepts files the retailer owns and items without files`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val ownedFileToken = Token.generate<IMAGE>()
        val cartItems = listOf(
            buildUpdateRequestCartItem(
                productOptionToken = option.token,
                customizations = listOf(ItemCustomization(fileToken = ownedFileToken.id)),
            ),
            buildUpdateRequestCartItem(
                productOptionToken = option.token,
                customizations = listOf(ItemCustomization(value_ = "Alice")),
            ),
        )

        assertThatCode {
            validator.validateImageCustomizationOwnership(
                products = listOf(product),
                cartItems = cartItems,
                productOptionTokenToProductOptions = mapOf(option.token to option),
                customizationValuesValidated = true,
                ownership = ImageCustomizationOwnership(mapOf(), setOf(ownedFileToken), mapOf(), null, mapOf()),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts a brand's file only on that brand's line`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val otherBrandOption = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val brandFileToken = Token.generate<IMAGE>()
        val ownership = ImageCustomizationOwnership(
            savedFileTokenByCustomizationToken = mapOf(),
            retailerOwnedImageTokens = setOf(),
            brandTokensByImageToken = mapOf(brandFileToken to setOf(option.brandToken)),
            retailerToken = null,
            ownerUserTokenByUnsavedImageToken = mapOf(),
        )
        val customizations = listOf(ItemCustomization(fileToken = brandFileToken.id))
        val productOptions = mapOf(option.token to option, otherBrandOption.token to otherBrandOption)
        every {
            stringTranslator.get("cart.errors.customization_missing_file", product.name)
        } returns "missing file"

        assertThatCode {
            validator.validateImageCustomizationOwnership(
                products = listOf(product),
                cartItems = listOf(buildUpdateRequestCartItem(option.token, customizations)),
                productOptionTokenToProductOptions = productOptions,
                customizationValuesValidated = true,
                ownership = ownership,
            )
        }.doesNotThrowAnyException()
        assertThatThrownBy {
            validator.validateImageCustomizationOwnership(
                products = listOf(product),
                cartItems = listOf(buildUpdateRequestCartItem(otherBrandOption.token, customizations)),
                productOptionTokenToProductOptions = productOptions,
                customizationValuesValidated = true,
                ownership = ownership,
            )
        }.isBadRequest("missing file")
    }

    @Test
    fun `rejects a submitted type that doesn't match the customization's configured type`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customization = buildCartProductCustomization(productToken = product.token, type = CustomizationType.LIST)
        val productWithCustomization = product.copy(customizations = listOf(customization))
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = CustomizationType.IMAGE,
                    fileToken = Token.generate<IMAGE>().id,
                ),
            ),
        )
        every {
            stringTranslator.get("cart.errors.customization_type_mismatch", product.name)
        } returns "type mismatch"

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(productWithCustomization),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest("type mismatch")
        assertOnlyCustomizationValidationRecorded(FailureReason.TYPE_MISMATCH, CustomizationTypeLabel.LIST)
    }

    @Test
    fun `resolves the cart item's product via productOptionToken, ignoring a missing or mismatched productToken`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customization = buildCartProductCustomization(productToken = product.token, type = CustomizationType.TEXT, required = true)
        val productWithCustomization = product.copy(customizations = listOf(customization))
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            productToken = null,
            customizations = listOf(),
        )
        every {
            stringTranslator.get("cart.errors.missing_required_customization", product.name)
        } returns "missing required customization"

        // The item omits productToken entirely, but is still resolved to its real product via productOptionToken,
        // so the missing-required-customization check still fires.
        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(productWithCustomization),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest("missing required customization")
    }

    @Test
    fun `null-type customization only enforces that a required answer is present`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customization = buildCartProductCustomization(productToken = product.token, type = null, required = true)
        val productWithCustomization = product.copy(customizations = listOf(customization))
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItemWithNoAnswer = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(productCustomizationToken = customization.token.id),
            ),
        )
        every {
            stringTranslator.get("cart.errors.missing_required_customization", product.name)
        } returns "missing required customization"

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(productWithCustomization),
                cartItems = listOf(cartItemWithNoAnswer),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest("missing required customization")

        val cartItemWithAnswer = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(productCustomizationToken = customization.token.id, value_ = "some answer"),
            ),
        )

        assertThatCode {
            validator.validateRequiredCustomizations(
                products = listOf(productWithCustomization),
                cartItems = listOf(cartItemWithAnswer),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.doesNotThrowAnyException()
        assertThatMetric(CustomizationCartWriteValidationMetric)
            .withLabels(
                Labels.OUTCOME withValue Outcome.ACCEPTED,
                Labels.FAILURE_REASON withValue FailureReason.NONE,
                Labels.CUSTOMIZATION_TYPE withValue CustomizationTypeLabel.UNKNOWN,
                Labels.CLIENT withValue Client.WEB,
            )
            .hasCountOf(1)
    }

    @Test
    fun `rejects a blank answer to a required TEXT customization`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.TEXT,
            required = true,
        )
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(productCustomizationToken = customization.token.id, type = CustomizationType.TEXT),
            ),
        )
        every {
            stringTranslator.get("cart.errors.missing_required_customization", product.name)
        } returns "missing required customization"

        assertThatThrownBy {
            validator.validateRequiredCustomizations(
                products = listOf(product.copy(customizations = listOf(customization))),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.isBadRequest("missing required customization")
    }

    @Test
    fun `accepts an active allowed value for a LIST customization from the android app`() {
        every { requestInformation.isAndroidApp } returns true
        every { requestInformation.isWeb } returns false
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val customization = buildCartProductCustomization(
            productToken = product.token,
            type = CustomizationType.LIST,
            activeAllowedValueTokens = setOf(allowedValueToken),
        )
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = CustomizationType.LIST,
                    allowedValueToken = allowedValueToken.id,
                ),
            ),
        )

        assertThatCode {
            validator.validateRequiredCustomizations(
                products = listOf(product.copy(customizations = listOf(customization))),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.doesNotThrowAnyException()
        assertOnlyCustomizationValidationRecorded(FailureReason.NONE, CustomizationTypeLabel.LIST, Client.ANDROID)
    }

    @Test
    fun `records an unowned image's type from the product's customization`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customization = buildCartProductCustomization(productToken = product.token, type = CustomizationType.IMAGE)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val fileToken = Token.generate<IMAGE>()
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(productCustomizationToken = customization.token.id, fileToken = fileToken.id),
            ),
        )
        every {
            stringTranslator.get("cart.errors.customization_missing_file", product.name)
        } returns "missing file"

        assertThatThrownBy {
            validator.validateImageCustomizationOwnership(
                products = listOf(product.copy(customizations = listOf(customization))),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
                customizationValuesValidated = true,
                ownership = ImageCustomizationOwnership(
                    savedFileTokenByCustomizationToken = mapOf(),
                    retailerOwnedImageTokens = setOf(),
                    brandTokensByImageToken = mapOf(),
                    retailerToken = Token.generate<RETAILER>(),
                    ownerUserTokenByUnsavedImageToken = mapOf(fileToken to Token.generate<USER>()),
                ),
            )
        }.isBadRequest("missing file")
        assertOnlyCustomizationValidationRecorded(FailureReason.FILE_NOT_OWNED, CustomizationTypeLabel.IMAGE)
    }

    @Test
    fun `records an IMAGE answer as accepted once, after its file passes the ownership check`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val customization = buildCartProductCustomization(productToken = product.token, type = CustomizationType.IMAGE)
        val productWithCustomization = product.copy(customizations = listOf(customization))
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val fileToken = Token.generate<IMAGE>()
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = customization.token.id,
                    type = CustomizationType.IMAGE,
                    fileToken = fileToken.id,
                ),
            ),
        )

        validator.validateRequiredCustomizations(
            products = listOf(productWithCustomization),
            cartItems = listOf(cartItem),
            productOptionTokenToProductOptions = mapOf(option.token to option),
        )
        assertThatMetric(CustomizationCartWriteValidationMetric).withAnyLabels().recordedNoMetrics()

        validator.validateImageCustomizationOwnership(
            products = listOf(productWithCustomization),
            cartItems = listOf(cartItem),
            productOptionTokenToProductOptions = mapOf(option.token to option),
            customizationValuesValidated = true,
            ownership = ImageCustomizationOwnership(
                savedFileTokenByCustomizationToken = mapOf(),
                retailerOwnedImageTokens = setOf(fileToken),
                brandTokensByImageToken = mapOf(),
                retailerToken = null,
                ownerUserTokenByUnsavedImageToken = mapOf(),
            ),
        )
        assertOnlyCustomizationValidationRecorded(FailureReason.NONE, CustomizationTypeLabel.IMAGE)
    }

    @Test
    fun `does not record an owned file as accepted when its answer value was not validated`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val fileToken = Token.generate<IMAGE>()
        val ownership = ImageCustomizationOwnership(
            savedFileTokenByCustomizationToken = mapOf(),
            retailerOwnedImageTokens = setOf(fileToken),
            brandTokensByImageToken = mapOf(),
            retailerToken = null,
            ownerUserTokenByUnsavedImageToken = mapOf(),
        )
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(ItemCustomization(fileToken = fileToken.id)),
        )

        validator.validateImageCustomizationOwnership(
            products = listOf(product),
            cartItems = listOf(cartItem),
            productOptionTokenToProductOptions = mapOf(option.token to option),
            ownership = ownership,
            customizationValuesValidated = false,
        )
        validator.validateImageCustomizationOwnership(
            products = listOf(product),
            cartItems = listOf(cartItem.copy(quantity = 0L)),
            productOptionTokenToProductOptions = mapOf(option.token to option),
            ownership = ownership,
            customizationValuesValidated = true,
        )
        validator.validateImageCustomizationOwnership(
            products = listOf(product),
            cartItems = listOf(cartItem),
            productOptionTokenToProductOptions = mapOf(option.token to option),
            ownership = ownership,
            customizationValuesValidated = true,
        )

        assertThatMetric(CustomizationCartWriteValidationMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `records an invariant observation for an answer to a customization absent from its product`() {
        val product = buildCartProduct(lifecycleState = PUBLISHED)
        val option = buildCartProductOption(productToken = product.token, lifecycleState = PUBLISHED)
        val cartItem = buildUpdateRequestCartItem(
            productOptionToken = option.token,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>().id,
                    type = CustomizationType.TEXT,
                    value_ = CUSTOMIZATION_ANSWER,
                ),
            ),
        )

        assertThatCode {
            validator.validateRequiredCustomizations(
                products = listOf(product),
                cartItems = listOf(cartItem),
                productOptionTokenToProductOptions = mapOf(option.token to option),
            )
        }.doesNotThrowAnyException()
        assertThatMetric(InvariantObservationMetric)
            .withLabels(
                InvariantObservationMetric.Labels.REPORTING_AREA withValue ProductArea.CUSTOMIZABLE_PRODUCTS.name,
                InvariantObservationMetric.Labels.KEY withValue "customization-answer-unknown-definition",
            )
            .hasCountOf(1)
        assertThatMetric(CustomizationCartWriteValidationMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun assertOnlyCustomizationValidationRecorded(
        failureReason: FailureReason,
        customizationType: CustomizationTypeLabel,
        client: Client = Client.WEB,
    ) {
        val outcome = if (failureReason == FailureReason.NONE) Outcome.ACCEPTED else Outcome.REJECTED
        assertThatMetric(CustomizationCartWriteValidationMetric)
            .withLabels(
                Labels.OUTCOME withValue outcome,
                Labels.FAILURE_REASON withValue failureReason,
                Labels.CUSTOMIZATION_TYPE withValue customizationType,
                Labels.CLIENT withValue client,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun onRetailerApp(isIos: Boolean, appVersion: String?) {
        every { requestInformation.isRetailerMobileApp } returns true
        every { requestInformation.isIosRetailerApp } returns isIos
        every { requestInformation.isAndroidRetailerApp } returns !isIos
        every { requestInformation.appVersion } returns appVersion
    }

    private fun stubUnsupportedCustomizationMessage(product: CartProductForCartUpdate) {
        every {
            stringTranslator.get("cart.errors.customization_not_supported_by_app", product.name)
        } returns UNSUPPORTED_CUSTOMIZATION_MESSAGE
    }

    internal enum class RejectedToken { PRODUCT, OPTION }

    companion object {
        @JvmStatic
        fun rejectionCases(): List<Arguments> = listOf(
            Arguments.of(DRAFT, PUBLISHED, RejectedToken.PRODUCT),
            Arguments.of(UNPUBLISHED, PUBLISHED, RejectedToken.PRODUCT),
            Arguments.of(PUBLISHED, DRAFT, RejectedToken.OPTION),
            Arguments.of(PUBLISHED, UNPUBLISHED, RejectedToken.OPTION),
            // Product is checked before option, so when both are unavailable the product token is rejected.
            Arguments.of(DRAFT, UNPUBLISHED, RejectedToken.PRODUCT),
        )

        @JvmStatic
        fun draftRejectionCasesWithUnpublishedAllowed(): List<Arguments> = listOf(
            Arguments.of(DRAFT, PUBLISHED, RejectedToken.PRODUCT),
            Arguments.of(PUBLISHED, DRAFT, RejectedToken.OPTION),
            // UNPUBLISHED product is allowed, so the DRAFT option is the rejected token.
            Arguments.of(UNPUBLISHED, DRAFT, RejectedToken.OPTION),
        )
    }
}

private fun buildCartProductCustomization(
    type: CustomizationType?,
): CartProductCustomization = CartProductCustomization(
    brandToken = Token.generate(),
    token = Token.generate(),
    minOrderQuantity = 0,
    additionalCharges = listOf(),
    active = true,
    productToken = Token.generate(),
    type = type,
)

private fun productOptionsFor(
    productToken: Token<PRODUCT>,
    vararg cartItems: UpdateRequestCartItem,
): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate> = cartItems.associate { cartItem ->
    cartItem.productOptionToken to buildCartProductOption(
        productToken = productToken,
        lifecycleState = PUBLISHED,
    ).copy(token = cartItem.productOptionToken)
}

private fun buildAnsweredItemCustomization(
    token: String? = Token.generate<ITEM_CUSTOMIZATION>().id,
): ItemCustomization = ItemCustomization(
    token = token,
    type = CustomizationType.TEXT,
    value_ = CUSTOMIZATION_ANSWER,
)

private fun buildAddedCartItem(
    productToken: Token<PRODUCT>,
): UpdateRequestCartItem = UpdateRequestCartItem(
    productToken = productToken,
    productOptionToken = Token.generate(),
    quantity = 1L,
)

private const val UNSUPPORTED_CUSTOMIZATION_MESSAGE = "unsupported customization"

private val MIN_IOS_VERSION = Version(major = 26, minor = 40, patch = 0)

private val MIN_ANDROID_VERSION = Version(major = 26, minor = 42, patch = 0)

private const val CUSTOMIZATION_ANSWER = "Ada"
