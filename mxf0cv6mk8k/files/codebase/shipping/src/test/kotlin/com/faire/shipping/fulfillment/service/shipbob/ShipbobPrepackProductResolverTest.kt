package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentCreatePrepackOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val PRODUCT_TOKEN_ID = "p_abc1234567"

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobPrepackProductResolverTest {
    private val productToken = PRODUCT_TOKEN_ID.toToken<PRODUCT>()

    @ParameterizedTest
    @CsvSource(
        delimiter = '~',
        nullValues = ["null"],
        value = [
            "Gingham Lounge Shorts~Red~GLS-RED~S,M,L~2,2,2~Prepack Gingham Lounge Shorts Red GLS-RED 2-2-2; S-L p_abc1234567",
            "Striped Sweater - BMW7421~Navy~bmw7421~S,M,L~3,2,1~Prepack Striped Sweater - BMW7421 Navy 3-2-1; S-L p_abc1234567",
            "Gingham Lounge Shorts~'   '~null~S,M~1,2~Prepack Gingham Lounge Shorts 1-2; S-M p_abc1234567",
            "Gingham Lounge Shorts~Red~null~M~6~Prepack Gingham Lounge Shorts Red 6; M p_abc1234567",
            "Gingham Lounge Shorts~null~null~-,-~2,4~Prepack Gingham Lounge Shorts 2-4 p_abc1234567",
        ],
    )
    fun `buildPrepackName formats product, variation, shared SKU, ratio, and product token`(
        productName: String,
        sharedVariationLabel: String?,
        sharedSku: String?,
        sizeLabels: String,
        quantities: String,
        expectedName: String,
    ) {
        val sizes = sizeLabels.split(",")
        val options = quantities.split(",").mapIndexed { index, quantity ->
            prepackOption(sizeLabel = sizes[index].takeUnless { it == "-" }, quantityInRecipe = quantity.toLong())
        }

        val name = ShipbobPrepackProductResolver.buildPrepackName(
            productToken = productToken,
            productName = productName,
            sharedVariationLabel = sharedVariationLabel,
            sharedSku = sharedSku,
            options = options,
        )

        assertThat(name).isEqualTo(expectedName)
    }

    @Test
    fun `buildPrepackName truncates product name to max length while preserving suffix and product token`() {
        val options = listOf(
            prepackOption(sizeLabel = "S"),
            prepackOption(sizeLabel = "L"),
        )
        val suffix = "Red GLS-RED 2-2; S-L $PRODUCT_TOKEN_ID"
        val exactProductName = "A".repeat(
            ShipbobPrepackProductResolver.MAX_PREPACK_NAME_LENGTH - "Prepack ".length - " ".length - suffix.length,
        )

        val exactName = ShipbobPrepackProductResolver.buildPrepackName(
            productToken = productToken,
            productName = exactProductName,
            sharedVariationLabel = "Red",
            sharedSku = "GLS-RED",
            options = options,
        )
        val oversizedName = ShipbobPrepackProductResolver.buildPrepackName(
            productToken = productToken,
            productName = "${exactProductName}ExtraCharacters",
            sharedVariationLabel = "Red",
            sharedSku = "GLS-RED",
            options = options,
        )

        assertThat(exactName).hasSize(ShipbobPrepackProductResolver.MAX_PREPACK_NAME_LENGTH)
        with(oversizedName) {
            assertThat(length).isEqualTo(ShipbobPrepackProductResolver.MAX_PREPACK_NAME_LENGTH)
            assertThat(this).endsWith(" $suffix")
        }
    }

    @Test
    fun `resolveCustomsWholesalePriceCents sums price times quantity and is null when any price is missing`() {
        val pricedOptions = listOf(
            prepackOption(quantityInRecipe = 2L, wholesalePriceCents = 1000L),
            prepackOption(quantityInRecipe = 3L, wholesalePriceCents = 1250L),
            prepackOption(quantityInRecipe = 1L, wholesalePriceCents = 1500L),
        )
        val optionsWithMissingPrice = pricedOptions + prepackOption(wholesalePriceCents = null)

        assertThat(ShipbobPrepackProductResolver.resolveCustomsWholesalePriceCents(pricedOptions)).isEqualTo(7250L)
        assertThat(ShipbobPrepackProductResolver.resolveCustomsWholesalePriceCents(optionsWithMissingPrice)).isNull()
    }

    @Test
    fun `resolveHsTariffCode returns first non-blank tariff code`() {
        val options = listOf(
            prepackOption(tariffCode = null),
            prepackOption(tariffCode = "   "),
            prepackOption(tariffCode = "6104.62.20"),
            prepackOption(tariffCode = "6104.63.20"),
        )
        val noTariffOptions = listOf(prepackOption(tariffCode = null), prepackOption(tariffCode = ""))

        assertThat(ShipbobPrepackProductResolver.resolveHsTariffCode(options)).isEqualTo("6104.62.20")
        assertThat(ShipbobPrepackProductResolver.resolveHsTariffCode(noTariffOptions)).isNull()
    }

    private fun prepackOption(
        sizeLabel: String? = "S",
        quantityInRecipe: Long = 2L,
        tariffCode: String? = null,
        wholesalePriceCents: Long? = null,
    ): FulfillmentCreatePrepackOption = FulfillmentCreatePrepackOption(
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        quantityInRecipe = quantityInRecipe,
        sizeLabel = sizeLabel,
        tariffCode = tariffCode,
        wholesalePriceCents = wholesalePriceCents,
    )
}
