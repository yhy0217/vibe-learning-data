package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCreatePrepackProductRequestTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = '~',
        value = [
            ";~Prepack product request must contain at least one option",
            "0~Prepack option quantities must be positive",
            "-2~Prepack option quantities must be positive",
            "2;3~Prepack product request must not contain duplicate option tokens",
        ],
    )
    fun `rejects invalid options`(quantities: String, expectedMessage: String) {
        val sharedToken = Token.generate<PRODUCT_OPTION>()
        val isDuplicateCase = expectedMessage.contains("duplicate")
        val options = quantities.split(";").filter { it.isNotBlank() }.map { quantity ->
            FulfillmentCreatePrepackOption(
                productOptionToken = if (isDuplicateCase) sharedToken else Token.generate(),
                quantityInRecipe = quantity.toLong(),
            )
        }

        assertThatIllegalArgumentException().isThrownBy {
            FulfillmentCreatePrepackProductRequest(
                vendorMatchToken = Token.generate(),
                productToken = Token.generate(),
                productName = "Gingham Lounge Shorts",
                madeInCountry = null,
                options = options,
            )
        }.withMessage(expectedMessage)
    }
}
