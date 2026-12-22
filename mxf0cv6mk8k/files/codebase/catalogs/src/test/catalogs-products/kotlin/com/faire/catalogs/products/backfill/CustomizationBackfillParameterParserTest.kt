package com.faire.catalogs.products.backfill

import com.faire.api.isIllegalArgumentException
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val FIRST_TOKEN = "pcus_first"
private const val SECOND_TOKEN = "pcus_second"

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class CustomizationBackfillParameterParserTest {
    @Test
    fun `parses tokens and skips blank entries`() {
        assertThat(CustomizationBackfillParameterParser.parseTokens<PRODUCT>(" p_first, ,p_second,"))
            .containsExactly("p_first".toToken(), "p_second".toToken())
    }

    @Test
    fun `parses counts by token and trims whitespace`() {
        assertThat(
            CustomizationBackfillParameterParser.parseCountsByToken<PRODUCT_CUSTOMIZATION>(
                " $FIRST_TOKEN:3, $SECOND_TOKEN : 0 ,",
            ),
        ).containsExactlyInAnyOrderEntriesOf(
            mapOf(FIRST_TOKEN.toToken<PRODUCT_CUSTOMIZATION>() to 3L, SECOND_TOKEN.toToken<PRODUCT_CUSTOMIZATION>() to 0L),
        )
    }

    @Test
    fun `parses no counts from a blank parameter`() {
        assertThat(CustomizationBackfillParameterParser.parseCountsByToken<PRODUCT_CUSTOMIZATION>(" ")).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = [FIRST_TOKEN, "$FIRST_TOKEN:", "$FIRST_TOKEN:two", "$FIRST_TOKEN:-1", "$FIRST_TOKEN:1:2", ":1"])
    fun `rejects a malformed count`(pair: String) {
        assertThatThrownBy {
            CustomizationBackfillParameterParser.parseCountsByToken<PRODUCT_CUSTOMIZATION>("$SECOND_TOKEN:1,$pair")
        }.isIllegalArgumentException("Expected token:value with a non-negative value but got \"$pair\"")
    }

    @Test
    fun `rejects a token listed twice`() {
        val pairs = "$FIRST_TOKEN:1,$SECOND_TOKEN:2,$FIRST_TOKEN:3"
        assertThatThrownBy {
            CustomizationBackfillParameterParser.parseCountsByToken<PRODUCT_CUSTOMIZATION>(pairs)
        }.isIllegalArgumentException("Each token may appear only once in \"$pairs\"")
    }
}
