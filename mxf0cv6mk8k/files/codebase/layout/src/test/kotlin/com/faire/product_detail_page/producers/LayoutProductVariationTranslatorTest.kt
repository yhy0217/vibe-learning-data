package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.product.EntryName
import com.faire.product_detail_page.producers.LayoutProductVariationTranslator.VariationStringIds
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

private const val PRODUCT_TOKEN = "p_product"
private const val REGULAR_OPTION_TOKEN = "po_regular"
private const val PREPACK_OPTION_TOKEN = "pc_prepack"
private const val COLOR_NAME = "Color"
private const val SIZE_NAME = "Size"
private const val RED_VALUE = "Red"
private const val SMALL_VALUE = "Small"
private const val TRANSLATED_COLOR_NAME = "Couleur"
private const val TRANSLATED_SIZE_NAME = "Taille"
private const val TRANSLATED_RED_VALUE = "Rouge"
private const val TRANSLATED_SMALL_VALUE = "Petit"
private const val PREPACK_DESCRIPTION = "2xS, 2xM"
private const val TRANSLATED_PREPACK_DESCRIPTION = "2xP, 2xM"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutProductVariationTranslatorTest {
    private val colorNameId = stringId(LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME)
    private val sizeNameId = stringId(LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME)
    private val redValueId = stringId(LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE)
    private val smallValueId = stringId(LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE)
    private val prepackDescriptionValueId = stringId(LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE)
    private val stringIds = VariationStringIds(
        entryNames = mapOf(
            EntryName(COLOR_NAME) to colorNameId,
            EntryName(SIZE_NAME) to sizeNameId,
        ),
        entryValues = mapOf(
            (EntryName(COLOR_NAME) to RED_VALUE) to redValueId,
            (EntryName(SIZE_NAME) to SMALL_VALUE) to smallValueId,
            (EntryName(SIZE_NAME) to PREPACK_DESCRIPTION) to prepackDescriptionValueId,
        ),
    )
    private val translations = mapOf(
        colorNameId to TRANSLATED_COLOR_NAME,
        sizeNameId to TRANSLATED_SIZE_NAME,
        redValueId to TRANSLATED_RED_VALUE,
        smallValueId to TRANSLATED_SMALL_VALUE,
        prepackDescriptionValueId to TRANSLATED_PREPACK_DESCRIPTION,
    )

    @Test
    fun `translates regular option variations and recomputes displayName`() {
        val option = ProductOption(
            token = REGULAR_OPTION_TOKEN,
            displayName = "$RED_VALUE / $SMALL_VALUE",
            variations = listOf(
                ProductVariation(name = COLOR_NAME, value_ = RED_VALUE, type = ProductVariationType.COLOR),
                ProductVariation(name = SIZE_NAME, value_ = SMALL_VALUE, type = ProductVariationType.SIZE),
            ),
        )

        val translated = LayoutProductVariationTranslator.translateOptions(
            options = listOf(option),
            stringIds = stringIds,
            translations = translations,
        ).single()

        with(translated) {
            assertThat(displayName).isEqualTo("$TRANSLATED_RED_VALUE / $TRANSLATED_SMALL_VALUE")
            assertThat(variations).containsExactly(
                ProductVariation(
                    name = TRANSLATED_COLOR_NAME,
                    value_ = TRANSLATED_RED_VALUE,
                    type = ProductVariationType.COLOR,
                ),
                ProductVariation(
                    name = TRANSLATED_SIZE_NAME,
                    value_ = TRANSLATED_SMALL_VALUE,
                    type = ProductVariationType.SIZE,
                ),
            )
        }
    }

    @Test
    fun `preserves prepack description on size variation and displayName while translating other variations`() {
        val prepackOption = ProductOption(
            token = PREPACK_OPTION_TOKEN,
            type = ProductOption.Type.PRE_PACK,
            displayName = PREPACK_DESCRIPTION,
            variations = listOf(
                ProductVariation(name = COLOR_NAME, value_ = RED_VALUE, type = ProductVariationType.COLOR),
                ProductVariation(name = SIZE_NAME, value_ = PREPACK_DESCRIPTION, type = ProductVariationType.SIZE),
            ),
        )

        val translated = LayoutProductVariationTranslator.translateOptions(
            options = listOf(prepackOption),
            stringIds = stringIds,
            translations = translations,
        ).single()

        with(translated) {
            assertThat(displayName).isEqualTo(PREPACK_DESCRIPTION)
            assertThat(variations).containsExactly(
                ProductVariation(
                    name = TRANSLATED_COLOR_NAME,
                    value_ = TRANSLATED_RED_VALUE,
                    type = ProductVariationType.COLOR,
                ),
                ProductVariation(
                    name = TRANSLATED_SIZE_NAME,
                    value_ = PREPACK_DESCRIPTION,
                    type = ProductVariationType.SIZE,
                ),
            )
        }
    }

    @Test
    fun `returns options unchanged when translations are empty`() {
        val option = ProductOption(
            token = REGULAR_OPTION_TOKEN,
            displayName = RED_VALUE,
            variations = listOf(
                ProductVariation(name = COLOR_NAME, value_ = RED_VALUE, type = ProductVariationType.COLOR),
            ),
        )

        val translated = LayoutProductVariationTranslator.translateOptions(
            options = listOf(option),
            stringIds = stringIds,
            translations = mapOf(),
        )

        assertThat(translated).containsExactly(option)
    }

    private fun stringId(field: LocalizableField): LocalizableStringId {
        return LocalizableStringId(PRODUCT_TOKEN, field, UUID.randomUUID())
    }
}
