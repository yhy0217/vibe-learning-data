package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DateWordParser
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Month

private val ACCEPTED_YEARS = 2026..2037

@TagProductArea(ProductArea.PREORDERS)
internal class DateWordParserTest {
    @ParameterizedTest
    @CsvSource(
        textBlock = """
            1,    1
            1st,  1
            2nd,  2
            3rd,  3
            4th,  4
            1er,  1
            5e,   5
            7º,   7
            8ª,   8
            31,   31""",
    )
    fun `reads a day with or without an ordinal suffix`(word: String, day: Int) {
        assertThat(DateWordParser.parseDay(word)).isEqualTo(day)
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "32", "abc", "123", "1xx"])
    fun `does not read words that are not a day of the month`(word: String) {
        assertThat(DateWordParser.parseDay(word)).isNull()
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            3,  3
            03, 3
            29, 29""",
    )
    fun `reads a one or two digit number`(word: String, number: Int) {
        assertThat(DateWordParser.parsePlainNumber(word)).isEqualTo(number)
    }

    @ParameterizedTest
    @ValueSource(strings = ["1st", "123", "march"])
    fun `does not read words that are not a one or two digit number`(word: String) {
        assertThat(DateWordParser.parsePlainNumber(word)).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = ["2026", "2037"])
    fun `reads a year inside the accepted range`(word: String) {
        assertThat(DateWordParser.parseYear(word, ACCEPTED_YEARS)).isEqualTo(word.toInt())
    }

    @ParameterizedTest
    @ValueSource(strings = ["2025", "2038", "27", "02027"])
    fun `does not read a year outside the accepted range or not four digits`(word: String) {
        assertThat(DateWordParser.parseYear(word, ACCEPTED_YEARS)).isNull()
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            98, 2098
            99, 2099
            00, 2100
            05, 2105""",
    )
    fun `reads a two-digit year as the accepted year ending in those digits`(word: String, year: Int) {
        assertThat(DateWordParser.parseTwoDigitYear(word, 2098..2105)).isEqualTo(year)
    }

    @ParameterizedTest
    @ValueSource(strings = ["25", "38", "6", "2027", "1st"])
    fun `does not read a two-digit year outside the accepted range or not two digits`(word: String) {
        assertThat(DateWordParser.parseTwoDigitYear(word, ACCEPTED_YEARS)).isNull()
    }

    @Test
    fun `reads month numbers 1 to 12`() {
        assertThat((1..12).map { DateWordParser.parseMonthNumber(it) }).containsExactly(*Month.entries.toTypedArray())
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 13])
    fun `does not read numbers outside 1 to 12 as a month`(number: Int) {
        assertThat(DateWordParser.parseMonthNumber(number)).isNull()
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            set,      SEPTEMBER
            out,      OCTOBER
            ago,      AUGUST
            sie,      AUGUST
            may,      MAY
            outubro,  OCTOBER
            setembro, SEPTEMBER
            agosto,   AUGUST
            sierpnia, AUGUST
            mar,      MARCH
            mai,      MAY
            maj,      MAY
            mayo,     MAY""",
    )
    fun `reads month names, including short names that are also ordinary words`(word: String, month: Month) {
        assertThat(DateWordParser.parseMonthName(word)).isEqualTo(month)
    }

    @ParameterizedTest
    @ValueSource(strings = ["ships", "preorder", "marchh"])
    fun `does not read words that are not month names`(word: String) {
        assertThat(DateWordParser.parseMonthName(word)).isNull()
    }

    @ParameterizedTest
    @CsvSource(
        nullValues = ["null"],
        textBlock = """
            2027, true
            0027, true
            27,   false
            20270, false
            null, false""",
    )
    fun `tells whether a word is a four digit number`(word: String?, isFourDigitNumber: Boolean) {
        assertThat(DateWordParser.isFourDigitNumber(word)).isEqualTo(isFourDigitNumber)
    }

    @ParameterizedTest
    @CsvSource(
        nullValues = ["null"],
        textBlock = """
            de,   true
            of,   true
            del,  false
            null, false""",
    )
    fun `tells whether a word is a filler word`(word: String?, isFiller: Boolean) {
        assertThat(DateWordParser.isFiller(word)).isEqualTo(isFiller)
    }
}
