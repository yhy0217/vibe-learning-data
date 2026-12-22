package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.validators.service.MeasurementsValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.measurements.MassUnit
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class MeasurementsValidatorTest {
    private val brandToken = Token.generate<BRAND>()
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val settings = mockk<Settings>()
    private val validator = MeasurementsValidator(stringTranslator, settings)

    @Test
    fun `hard-fails a weight with no unit when the setting is off`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns false
        val logger = RecordingImportLogger()
        val row = row(itemWeight = 3.0)

        val valid = validator.validate(row, logger)

        assertThat(valid).isFalse()
        assertThat(logger.rowErrors).isNotEmpty()
        assertThat(row.productOrOptionData.itemWeight).isEqualTo(3.0)
        assertThat(row.productOrOptionData.invalidOptionalCells).isEmpty()
    }

    @Test
    fun `drops a weight with no unit and records the original value when the setting is on`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val logger = RecordingImportLogger()
        val row = row(itemWeight = 3.0)

        val valid = validator.validate(row, logger)

        assertThat(valid).isTrue()
        assertThat(logger.rowErrors).isEmpty()
        assertThat(row.productOrOptionData.itemWeight).isNull()
        with(row.productOrOptionData.invalidOptionalCells.single()) {
            assertThat(columnIdentifier).isEqualTo(ITEM_WEIGHT)
            assertThat(value).isEqualTo("3.0")
        }
    }

    @Test
    fun `leaves a complete weight pair unchanged when the setting is on`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
        val logger = RecordingImportLogger()
        val row = row(itemWeight = 3.0, itemWeightUnit = MassUnit.KILOGRAMS)

        val valid = validator.validate(row, logger)

        assertThat(valid).isTrue()
        assertThat(logger.rowErrors).isEmpty()
        assertThat(row.productOrOptionData.itemWeight).isEqualTo(3.0)
        assertThat(row.productOrOptionData.itemWeightUnit).isEqualTo(MassUnit.KILOGRAMS)
        assertThat(row.productOrOptionData.invalidOptionalCells).isEmpty()
    }

    private fun row(
        itemWeight: Double?,
        itemWeightUnit: MassUnit? = null,
    ): ProductOrOptionDataRow {
        val data = ProductOrOptionData(
            brandToken = brandToken,
            itemWeight = itemWeight,
            itemWeightUnit = itemWeightUnit,
        ).apply { setSellingMethod(SellingMethod.BY_THE_CASE) }
        return ProductOrOptionDataRow(rowNumber = 1, productOrOptionData = data, rowGroupHasErrors = false)
    }
}
