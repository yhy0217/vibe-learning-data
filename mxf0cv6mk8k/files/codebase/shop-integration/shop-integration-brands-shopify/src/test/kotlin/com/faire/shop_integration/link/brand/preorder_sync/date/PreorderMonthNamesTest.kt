package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Month
import java.time.format.TextStyle

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderMonthNamesTest {
    @ParameterizedTest
    @CsvSource(
        textBlock = """
            january,   JANUARY
            jan,       JANUARY
            januar,    JANUARY
            styczen,   JANUARY
            fevrier,   FEBRUARY
            march,     MARCH
            mar,       MARCH
            marz,      MARCH
            marzo,     MARCH
            mars,      MARCH
            maart,     MARCH
            marts,     MARCH
            marca,     MARCH
            marzec,    MARCH
            marco,     MARCH
            may,       MAY
            mai,       MAY
            maj,       MAY
            mayo,      MAY
            maggio,    MAY
            juli,      JULY
            set,       SEPTEMBER
            out,       OCTOBER
            okt,       OCTOBER
            dezember,  DECEMBER
            diciembre, DECEMBER""",
    )
    fun `reads month names in every supported language`(word: String, month: Month) {
        assertThat(PreorderMonthNames.monthOf(word)).isEqualTo(month)
    }

    @ParameterizedTest
    @ValueSource(strings = ["ships", "preorder", "2027", "", "marchh"])
    fun `does not read words that are not month names`(word: String) {
        assertThat(PreorderMonthNames.monthOf(word)).isNull()
    }

    @Test
    fun `never reads a month name as a different month`() {
        val monthNames = LocaleKey.ALL_LOCALES.flatMap { locale ->
            Month.entries.flatMap { month ->
                TextStyle.entries.map { style ->
                    month to PreorderTextNormalizer.compact(month.getDisplayName(style, locale.toJavaLocale()))
                }
            }
        }

        assertThat(monthNames).allSatisfy { (month, compactName) ->
            assertThat(PreorderMonthNames.monthOf(compactName)).isIn(month, null)
        }
    }
}
