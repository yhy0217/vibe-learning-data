package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.xlsx.colors.XlsxColorEnum
import com.faire.xlsx.colors.XlsxColorRGB
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnHeaderColor

internal object PostActivationLinesheetStyleProperties {
    val PRODUCT_INFO_GROUP_COLUMN_COLOR = ColumnHeaderColor(
        primary = XlsxColorEnum.DARK_GREEN.color,
        secondary = XlsxColorEnum.LIGHT_GREEN.color,
    )

    val PRODUCT_IMAGE_GROUP_COLOR = ColumnHeaderColor(
        primary = XlsxColorEnum.DARK_YELLOW.color,
        secondary = XlsxColorEnum.LIGHT_YELLOW.color,
    )

    val PRODUCT_OPTION_GROUP_COLOR = ColumnHeaderColor(
        primary = XlsxColorEnum.DARK_CYAN.color,
        secondary = XlsxColorEnum.LIGHT_CYAN.color,
    )

    val ATTRIBUTE_GROUP_COLOR = ColumnHeaderColor(
        primary = XlsxColorEnum.DARK_PINK.color,
        secondary = XlsxColorEnum.LIGHT_PINK.color,
    )

    val SHIPMENT_GROUP_COLOR = ColumnHeaderColor(
        primary = XlsxColorEnum.DARK_BLUE.color,
        secondary = XlsxColorEnum.LIGHT_BLUE.color,
    )

    val INVENTORY_GROUP_COLOR = ColumnHeaderColor(
        primary = XlsxColorEnum.DARK_CYAN.color,
        secondary = XlsxColorEnum.LIGHT_CYAN.color,
    )

    val CUSTOMIZATION_GROUP_COLOR = ColumnHeaderColor(
        primary = XlsxColorEnum.DARK_PURPLE.color,
        secondary = XlsxColorEnum.PURPLE.color,
    )

    val OPTIONAL_HEADER_COLOR_V2 = ColumnHeaderColor(
        primary = XlsxColorType.RGBColor(XlsxColorRGB(240, 240, 240)),
        secondary = XlsxColorType.RGBColor(XlsxColorRGB(240, 240, 240)),
    )

    val REQUIRED_HEADER_COLOR_V2 = ColumnHeaderColor(
        primary = XlsxColorType.RGBColor(XlsxColorRGB(227, 236, 251)),
        secondary = XlsxColorType.RGBColor(XlsxColorRGB(227, 236, 251)),
    )

    val REQ_HEADER_TEXT_COLOR = XlsxColorEnum.INDEXED_LIGHT_BLUE.color
    val OPT_HEADER_TEXT_COLOR = XlsxColorEnum.INDEXED_GREY_40_PERCENT.color

    const val WIDE_COLUMN_WIDTH = 55
    const val NORMAL_COLUMN_WIDTH = 45
    const val SMALL_COLUMN_WIDTH = 35

    private const val HEADER_FIT_PADDING_CHARACTERS = 2

    fun headerFitWidth(displayName: String): Int = displayName.length + HEADER_FIT_PADDING_CHARACTERS
}
