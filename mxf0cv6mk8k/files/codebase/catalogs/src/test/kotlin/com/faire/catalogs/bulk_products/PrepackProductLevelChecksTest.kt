package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.validators.service.PrepackProductLevelChecks
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.xlsx.columns.EditablePriceColumn
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PrepackProductLevelChecksTest {
    @Test
    fun `returns TesterPriceOnPrepack when tester price is non-blank`() {
        val error = PrepackProductLevelChecks.check(
            testerPrice = moneyOf(20_00L, CurrencyUnit.USD),
            hasCustomization = false,
        )

        assertThat(error).isEqualTo(PrepackProductLevelChecks.Error.TesterPriceOnPrepack)
    }

    @Test
    fun `accepts the magic BLANK tester price`() {
        val error = PrepackProductLevelChecks.check(
            testerPrice = EditablePriceColumn.BLANK,
            hasCustomization = false,
        )

        assertThat(error).isNull()
    }

    @Test
    fun `returns CustomizationsOnPrepack when hasCustomization is true`() {
        val error = PrepackProductLevelChecks.check(testerPrice = null, hasCustomization = true)

        assertThat(error).isEqualTo(PrepackProductLevelChecks.Error.CustomizationsOnPrepack)
    }

    @Test
    fun `returns null when neither tester nor customization is set`() {
        assertThat(PrepackProductLevelChecks.check(testerPrice = null, hasCustomization = null)).isNull()
        assertThat(PrepackProductLevelChecks.check(testerPrice = null, hasCustomization = false)).isNull()
    }
}
