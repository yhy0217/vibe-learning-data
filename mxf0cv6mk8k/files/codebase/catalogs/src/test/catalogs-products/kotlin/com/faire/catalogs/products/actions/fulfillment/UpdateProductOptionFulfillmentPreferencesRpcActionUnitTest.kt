package com.faire.catalogs.products.actions.fulfillment

import com.faire.api.isNotFound
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductOptionFulfillmentPreferencesRpcAction
import com.faire.catalogs.products.fulfillment.service.FulfillmentPreferencesUpdateOwnershipValidator
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.FakeOwningBrandCache
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class UpdateProductOptionFulfillmentPreferencesRpcActionUnitTest {
    private val recordedUpdates = mutableListOf<Pair<Token<BRAND>, List<FulfillmentPreferencesUpdate>>>()
    private val fulfillmentPreferencesService = mockk<ProductOptionFulfillmentPreferencesService> {
        every { updateFulfillmentPreferences(any(), any()) } answers {
            recordedUpdates += firstArg<Token<BRAND>>() to secondArg()
        }
    }
    private val owningBrandCache = FakeOwningBrandCache()
    private val action = UpdateProductOptionFulfillmentPreferencesRpcAction(
        fulfillmentPreferencesService = fulfillmentPreferencesService,
        ownershipValidator = FulfillmentPreferencesUpdateOwnershipValidator(owningBrandCache),
    )

    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val otherOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `updates preferences when all options belong to the same brand`() {
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(otherOptionToken, brandToken)
        val request = UpdateProductFulfillmentPreferencesRequest(
            updates = listOf(
                FulfillmentPreferencesUpdate(productOptionToken = optionToken.id),
                FulfillmentPreferencesUpdate(productOptionToken = otherOptionToken.id),
            ),
        )

        val response = action.UpdateProductOptionFulfillmentPreferences(request)

        assertThat(response).isEqualTo(UpdateProductFulfillmentPreferencesResponse())
        assertThat(recordedUpdates).containsExactly(brandToken to request.updates)
    }

    @Test
    fun `throws not found when updates include options from multiple brands`() {
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(otherOptionToken, otherBrandToken)
        val request = UpdateProductFulfillmentPreferencesRequest(
            updates = listOf(
                FulfillmentPreferencesUpdate(productOptionToken = optionToken.id),
                FulfillmentPreferencesUpdate(productOptionToken = otherOptionToken.id),
            ),
        )

        assertThatThrownBy {
            action.UpdateProductOptionFulfillmentPreferences(request)
        }.isNotFound("Options not found")

        assertThat(recordedUpdates).isEmpty()
    }

    @Test
    fun `throws not found when an option does not exist`() {
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        val request = UpdateProductFulfillmentPreferencesRequest(
            updates = listOf(
                FulfillmentPreferencesUpdate(productOptionToken = optionToken.id),
                FulfillmentPreferencesUpdate(productOptionToken = otherOptionToken.id),
            ),
        )

        assertThatThrownBy {
            action.UpdateProductOptionFulfillmentPreferences(request)
        }.isNotFound("Options not found")

        assertThat(recordedUpdates).isEmpty()
    }
}
