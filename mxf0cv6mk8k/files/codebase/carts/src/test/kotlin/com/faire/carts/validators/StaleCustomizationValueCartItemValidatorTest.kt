package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class StaleCustomizationValueCartItemValidatorTest {
    private val issueBuilder = mockk<CartItemIssueBuilder>()
    private val validator = StaleCustomizationValueCartItemValidator(issueBuilder)

    @Test
    fun `does not match a TEXT answer within the configured limit`() {
        assertThat(validator.match(buildCartItem(withTextAnswer("hi", maxChars = 5L)), retailer = null))
            .isFalse()
    }

    @Test
    fun `matches a TEXT answer that now exceeds the configured limit`() {
        assertThat(validator.match(buildCartItem(withTextAnswer("too long", maxChars = 5L)), retailer = null))
            .isTrue()
    }

    @Test
    fun `does not match a TEXT answer within the code point limit that uses supplementary characters`() {
        // "😀😀" is 2 code points but 4 UTF-16 code units; must be counted as code points, not .length.
        assertThat(validator.match(buildCartItem(withTextAnswer("😀😀", maxChars = 2L)), retailer = null))
            .isFalse()
    }

    @Test
    fun `matches a LIST answer whose allowed value was deactivated`() {
        val stillActive = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val nowInactive = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        assertThat(
            validator.match(
                buildCartItem(withListAnswer(nowInactive, activeAllowedValueTokens = setOf(stillActive))),
                retailer = null,
            ),
        ).isTrue()
    }

    @Test
    fun `does not match a LIST answer that is still an active allowed value`() {
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        assertThat(
            validator.match(
                buildCartItem(withListAnswer(allowedValueToken, activeAllowedValueTokens = setOf(allowedValueToken))),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `matches an IMAGE answer that is missing its file`() {
        assertThat(validator.match(buildCartItem(withImageAnswer(fileToken = null)), retailer = null))
            .isTrue()
    }

    @Test
    fun `does not match an IMAGE answer that still has its file`() {
        assertThat(validator.match(buildCartItem(withImageAnswer(fileToken = Token.generate<IMAGE>())), retailer = null))
            .isFalse()
    }

    @Test
    fun `matches when the answered type no longer matches the current type`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.LIST,
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = "hi",
        )
        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    customizations = listOf(itemCustomization),
                    appliedCustomizations = listOf(productCustomization),
                ),
                retailer = null,
            ),
        ).isTrue()
    }

    @Test
    fun `matches when toggle on and content hash differs with same version prefix`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val brandToken = Token.generate<BRAND>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.TEXT,
            contentHash = "v1:hash2",
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = "hi",
        )
        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    brandToken = brandToken,
                    customizations = listOf(itemCustomization),
                    appliedCustomizations = listOf(productCustomization),
                    answeredCustomizationContentHashes = mapOf(customizationToken to "v1:hash1"),
                ),
                retailer = null,
            ),
        ).isTrue()
    }

    @Test
    fun `does not match when toggle on but content hash is the same`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val brandToken = Token.generate<BRAND>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.TEXT,
            contentHash = "v1:hash1",
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = "hi",
        )
        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    brandToken = brandToken,
                    customizations = listOf(itemCustomization),
                    appliedCustomizations = listOf(productCustomization),
                    answeredCustomizationContentHashes = mapOf(customizationToken to "v1:hash1"),
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `does not match when answered hash is null`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val brandToken = Token.generate<BRAND>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.TEXT,
            contentHash = "v1:hash2",
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = "hi",
        )
        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    brandToken = brandToken,
                    customizations = listOf(itemCustomization),
                    appliedCustomizations = listOf(productCustomization),
                    answeredCustomizationContentHashes = mapOf(),
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `does not match when current hash is null`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val brandToken = Token.generate<BRAND>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.TEXT,
            contentHash = null,
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = "hi",
        )
        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    brandToken = brandToken,
                    customizations = listOf(itemCustomization),
                    appliedCustomizations = listOf(productCustomization),
                    answeredCustomizationContentHashes = mapOf(customizationToken to "v1:hash1"),
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `does not match when version prefix differs`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val brandToken = Token.generate<BRAND>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.TEXT,
            contentHash = "v2:hash2",
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = "hi",
        )
        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    brandToken = brandToken,
                    customizations = listOf(itemCustomization),
                    appliedCustomizations = listOf(productCustomization),
                    answeredCustomizationContentHashes = mapOf(customizationToken to "v1:hash1"),
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    private fun withTextAnswer(value: String, maxChars: Long): Pair<ItemCustomization, CartProductCustomization> {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.TEXT,
            retailerInputMaxChars = maxChars,
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.TEXT,
            value_ = value,
        )
        return itemCustomization to productCustomization
    }

    private fun withListAnswer(
        allowedValueToken: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>,
        activeAllowedValueTokens: Set<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>>,
    ): Pair<ItemCustomization, CartProductCustomization> {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.LIST,
            activeAllowedValueTokens = activeAllowedValueTokens,
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.LIST,
            allowedValueToken = allowedValueToken.id,
        )
        return itemCustomization to productCustomization
    }

    private fun withImageAnswer(fileToken: Token<IMAGE>?): Pair<ItemCustomization, CartProductCustomization> {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productCustomization = buildCartProductCustomization(
            token = customizationToken,
            type = CustomizationType.IMAGE,
        )
        val itemCustomization = ItemCustomization(
            productCustomizationToken = customizationToken.id,
            type = CustomizationType.IMAGE,
            fileToken = fileToken?.id,
        )
        return itemCustomization to productCustomization
    }

    private fun buildCartItem(answer: Pair<ItemCustomization, CartProductCustomization>) =
        CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
            customizations = listOf(answer.first),
            appliedCustomizations = listOf(answer.second),
        )

    private fun buildCartProductCustomization(
        token: Token<PRODUCT_CUSTOMIZATION>,
        type: CustomizationType?,
        retailerInputMaxChars: Long? = null,
        activeAllowedValueTokens: Set<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>>? = null,
        contentHash: String? = null,
    ): CartProductCustomization = CartProductCustomization(
        brandToken = Token.generate<BRAND>(),
        token = token,
        minOrderQuantity = 1L,
        additionalCharges = listOf(),
        active = true,
        productToken = Token.generate<PRODUCT>(),
        type = type,
        retailerInputMaxChars = retailerInputMaxChars,
        activeAllowedValueTokens = activeAllowedValueTokens,
        contentHash = contentHash,
    )
}
