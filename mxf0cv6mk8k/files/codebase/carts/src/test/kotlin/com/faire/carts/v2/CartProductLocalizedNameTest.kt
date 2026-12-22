package com.faire.carts.v2

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

private const val UNTRANSLATED_NAME = "Gingerbread house"
private const val LOCALIZED_NAME = "Peperkoekhuisje"

@TagProductArea(ProductArea.CART)
internal class CartProductLocalizedNameTest {
    private val cartProduct = CartProduct(
        token = Token.generate(),
        brandToken = Token.generate(),
        untranslatedName = UNTRANSLATED_NAME,
        name = null,
        taxonomyTypeToken = null,
        isOpenSizing = false,
        perStyleMinOrderQuantity = 0,
        unitMultiplier = null,
        minOrderQuantity = null,
        allowSalesWhenOutOfStock = null,
        nonReturnableReason = null,
        customizations = listOf(),
        bestImage = null,
        preorderable = false,
        expectedShipWindow = null,
        custom = false,
        isDeleted = false,
        testerPrices = listOf(),
        makerBestSeller = null,
        firstPurchasableAt = null,
        merchandisingType = null,
        madeInCountry = null,
    )

    @Test
    fun `cart retrieval uses the localized name when present`() {
        assertThat(cartProduct.toCartProductForCartRetrieval(LOCALIZED_NAME).name).isEqualTo(LOCALIZED_NAME)
    }

    @Test
    fun `cart update uses the localized name when present`() {
        assertThat(cartProduct.toCartProductForCartUpdate(LOCALIZED_NAME).name).isEqualTo(LOCALIZED_NAME)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["", "   "])
    fun `cart retrieval falls back to the untranslated name when the localized name is missing or blank`(
        localizedName: String?,
    ) {
        assertThat(cartProduct.toCartProductForCartRetrieval(localizedName).name).isEqualTo(UNTRANSLATED_NAME)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["", "   "])
    fun `cart update falls back to the untranslated name when the localized name is missing or blank`(
        localizedName: String?,
    ) {
        assertThat(cartProduct.toCartProductForCartUpdate(localizedName).name).isEqualTo(UNTRANSLATED_NAME)
    }
}
