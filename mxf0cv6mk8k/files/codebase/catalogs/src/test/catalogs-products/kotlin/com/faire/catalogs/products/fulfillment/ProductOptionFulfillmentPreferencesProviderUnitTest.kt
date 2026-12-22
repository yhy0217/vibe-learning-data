package com.faire.catalogs.products.fulfillment

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.catalogs.products.fulfillment.service.FulfillmentPreferencesUpdateOwnershipValidator
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesProvider
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.FakeOwningBrandCache
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionFulfillmentPreferencesProviderUnitTest {
    private val recordedUpdates = mutableListOf<Pair<Token<BRAND>, List<FulfillmentPreferencesUpdate>>>()
    private val fulfillmentPreferencesService = mockk<ProductOptionFulfillmentPreferencesService> {
        every { updateFulfillmentPreferences(any(), any()) } answers {
            recordedUpdates += firstArg<Token<BRAND>>() to secondArg()
        }
    }
    private val owningBrandCache = FakeOwningBrandCache()
    private val provider = ProductOptionFulfillmentPreferencesProvider(
        fulfillmentPreferencesService = fulfillmentPreferencesService,
        ownershipValidator = FulfillmentPreferencesUpdateOwnershipValidator(owningBrandCache),
    )

    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val otherOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `updates preferences when all options belong to the brand`() {
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(otherOptionToken, brandToken)
        val updates = listOf(
            FulfillmentPreferencesUpdate(productOptionToken = optionToken.id),
            FulfillmentPreferencesUpdate(productOptionToken = otherOptionToken.id),
        )

        provider.updateFulfillmentPreferences(brandToken, updates)

        assertThat(recordedUpdates).containsExactly(brandToken to updates)
    }

    @Test
    fun `does nothing when there are no updates`() {
        provider.updateFulfillmentPreferences(brandToken, listOf())

        assertThat(recordedUpdates).isEmpty()
    }

    @Test
    fun `throws not found when an option belongs to another brand`() {
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(otherOptionToken, otherBrandToken)
        val updates = listOf(
            FulfillmentPreferencesUpdate(productOptionToken = optionToken.id),
            FulfillmentPreferencesUpdate(productOptionToken = otherOptionToken.id),
        )

        assertThatThrownBy { provider.updateFulfillmentPreferences(brandToken, updates) }
            .isNotFound("Options not found")

        assertThat(recordedUpdates).isEmpty()
    }

    @Test
    fun `throws not found when every option belongs to another brand`() {
        owningBrandCache.setOwningBrandForOption(optionToken, otherBrandToken)

        assertThatThrownBy {
            provider.updateFulfillmentPreferences(
                brandToken,
                listOf(FulfillmentPreferencesUpdate(productOptionToken = optionToken.id)),
            )
        }.isNotFound("Options not found")

        assertThat(recordedUpdates).isEmpty()
    }

    @Test
    fun `throws bad request when an option token is duplicated`() {
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        val update = FulfillmentPreferencesUpdate(productOptionToken = optionToken.id)

        assertThatThrownBy { provider.updateFulfillmentPreferences(brandToken, listOf(update, update)) }
            .isBadRequest()

        assertThat(recordedUpdates).isEmpty()
    }
}
