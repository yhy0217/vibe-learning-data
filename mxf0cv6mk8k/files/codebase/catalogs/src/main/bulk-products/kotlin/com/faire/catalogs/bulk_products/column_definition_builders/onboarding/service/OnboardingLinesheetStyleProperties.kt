package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.localization.StringTranslator
import com.faire.xlsx.colors.XlsxColorEnum
import com.faire.xlsx.colors.XlsxColorRGB
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnHeaderColor

internal object OnboardingLinesheetStyleProperties {
    val REQUIRED_HEADER_COLOR = ColumnHeaderColor(
        primary = XlsxColorType.RGBColor(XlsxColorRGB(227, 236, 251)),
        secondary = XlsxColorType.RGBColor(XlsxColorRGB(227, 236, 251)),
    )
    val OPTIONAL_HEADER_COLOR = ColumnHeaderColor(
        primary = XlsxColorType.RGBColor(XlsxColorRGB(240, 240, 240)),
        secondary = XlsxColorType.RGBColor(XlsxColorRGB(240, 240, 240)),
    )

    val REQUIRED_HEADER_TEXT_COLOR = XlsxColorEnum.INDEXED_LIGHT_BLUE.color
    val OPTIONAL_HEADER_TEXT_COLOR = XlsxColorEnum.INDEXED_GREY_40_PERCENT.color

    const val WIDE_COLUMN_WIDTH = 55
    const val NORMAL_COLUMN_WIDTH = 45
    const val SMALL_COLUMN_WIDTH = 35
}

internal fun String.withExamplePrefix(stringTranslator: StringTranslator): String {
    return "${stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.prefix_singular")} $this"
}
