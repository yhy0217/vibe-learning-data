package com.faire.carts.v2

import com.faire.carts.CartProductOptionFixture
import com.faire.catalogs.products.VariationFields
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartProductOptionForCartRetrievalTest {

    @Test
    fun `style name uses localized variation fields when available`() {
        val cartProductOption = CartProductOptionFixture.create(
            untranslatedName = "Untranslated Name",
            name = "Option Name",
        )

        val result = cartProductOption.toCartProductOptionForCartRetrieval(
            localizedVariationFields = VariationFields(
                styleName = "Localized Style",
                styleGroupName = "Localized Group",
            ),
            englishVariationFields = VariationFields(
                styleName = "English Style",
                styleGroupName = "English Group",
            ),
            availableQuantity = InventoryQuantity.Untracked,
        )

        with(result) {
            assertThat(styleName).isEqualTo("Localized Style")
            assertThat(styleGroupName).isEqualTo("Localized Group")
        }
    }

    @Test
    fun `style name falls back to english fields when localization missing`() {
        val cartProductOption = CartProductOptionFixture.create(
            untranslatedName = "Untranslated Name",
            name = null,
        )

        val result = cartProductOption.toCartProductOptionForCartRetrieval(
            localizedVariationFields = null,
            englishVariationFields = VariationFields(
                styleName = "English Style",
                styleGroupName = "English Group",
            ),
            availableQuantity = InventoryQuantity.Untracked,
        )

        with(result) {
            assertThat(styleName).isEqualTo("English Style")
            assertThat(styleGroupName).isEqualTo("English Group")
        }
    }

    @Test
    fun `style name handles empty localized fields by falling back to english`() {
        val cartProductOption = CartProductOptionFixture.create(
            untranslatedName = "Untranslated Name",
        )

        val result = cartProductOption.toCartProductOptionForCartRetrieval(
            localizedVariationFields = VariationFields(
                styleName = "",
                styleGroupName = "",
            ),
            englishVariationFields = VariationFields(
                styleName = "English Style",
                styleGroupName = "English Group",
            ),
            availableQuantity = InventoryQuantity.Untracked,
        )

        with(result) {
            assertThat(styleName).isEqualTo("English Style")
            assertThat(styleGroupName).isEqualTo("English Group")
        }
    }

    @Test
    fun `style name handles both null variation fields`() {
        val cartProductOption = CartProductOptionFixture.create(
            untranslatedName = "Untranslated Name",
        )

        val result = cartProductOption.toCartProductOptionForCartRetrieval(
            localizedVariationFields = null,
            englishVariationFields = null,
            availableQuantity = InventoryQuantity.Untracked,
        )

        with(result) {
            assertThat(styleName).isNull()
            assertThat(styleGroupName).isNull()
        }
    }
}
