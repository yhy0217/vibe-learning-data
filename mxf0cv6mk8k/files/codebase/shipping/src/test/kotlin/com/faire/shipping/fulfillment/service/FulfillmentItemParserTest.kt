package com.faire.shipping.fulfillment.service

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.proto.FulfillmentItem
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentItemParserTest {
    private val product1 = Token.generate<PRODUCT>()
    private val product2 = Token.generate<PRODUCT>()
    private val option1 = Token.generate<PRODUCT_OPTION>()
    private val option2 = Token.generate<PRODUCT_OPTION>()
    private val prepack = Token.generate<PREPACK>()

    @Test
    fun `parses valid loose and prepack items`() {
        val parsed = FulfillmentItemParser.parse(
            listOf(
                FulfillmentItem(productOptionToken = option1.id, quantity = 2),
                FulfillmentItem(
                    productOptionToken = option2.id,
                    quantity = 4,
                    productCollectionToken = prepack.id,
                    productToken = product1.id,
                ),
            ),
        )

        assertThat(parsed).containsExactly(
            ParsedFulfillmentItem(option1, 2, FulfillmentRequestItemType.REGULAR),
            ParsedFulfillmentItem(option2, 4, FulfillmentRequestItemType.REGULAR, prepack, product1),
        )
    }

    @Test
    fun `rejects invalid tokens, missing productToken, and mismatched group productTokens`() {
        val invalid = Token.generate<RETAILER>().id
        assertThatThrownBy {
            FulfillmentItemParser.parse(
                listOf(FulfillmentItem(productOptionToken = option1.id, quantity = 2, productCollectionToken = invalid, productToken = product1.id)),
            )
        }.isBadRequest("Invalid productCollectionToken: $invalid")

        assertThatThrownBy {
            FulfillmentItemParser.parse(
                listOf(FulfillmentItem(productOptionToken = option1.id, quantity = 2, productCollectionToken = prepack.id, productToken = invalid)),
            )
        }.isBadRequest("Invalid productToken: $invalid")

        assertThatThrownBy {
            FulfillmentItemParser.parse(
                listOf(FulfillmentItem(productOptionToken = option1.id, quantity = 2, productCollectionToken = prepack.id)),
            )
        }.isBadRequest("productToken is required when productCollectionToken is set")

        assertThatThrownBy {
            FulfillmentItemParser.parse(
                listOf(
                    FulfillmentItem(productOptionToken = option1.id, quantity = 2, productCollectionToken = prepack.id, productToken = product1.id),
                    FulfillmentItem(productOptionToken = option2.id, quantity = 4, productCollectionToken = prepack.id, productToken = product2.id),
                ),
            )
        }.isBadRequest("All items for productCollectionToken $prepack must share the same productToken")

        assertThatThrownBy {
            FulfillmentItemParser.parse(
                listOf(
                    FulfillmentItem(productOptionToken = option1.id, quantity = 2),
                    FulfillmentItem(productOptionToken = option1.id, quantity = 3),
                ),
            )
        }.isBadRequest("Duplicate items for same product option and item type")
    }
}
