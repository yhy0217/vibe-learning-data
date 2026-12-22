package com.faire.catalogs.bulk_products.service

import com.faire.localization.StringTranslator

internal enum class SellingMethod {
    BY_THE_CASE,
    BY_THE_ITEM,
    OPEN_SIZING,
    ;

    companion object {
        fun from(value: String, stringTranslator: StringTranslator): SellingMethod? {
            return SellingMethod.entries
                .singleOrNull { getLocalizedEnumValue(it, stringTranslator).equals(value, ignoreCase = true) }
        }

        fun toLocalizedString(value: SellingMethod, stringTranslator: StringTranslator): String {
            return getLocalizedEnumValue(value, stringTranslator)
        }

        private fun getLocalizedEnumValue(
            type: SellingMethod,
            stringTranslator: StringTranslator,
        ): String = when (type) {
            BY_THE_CASE -> stringTranslator.get("xlsx_bulk_uploader.by_the_case_selling_method")
            BY_THE_ITEM -> stringTranslator.get("xlsx_bulk_uploader.by_the_item_selling_method")
            OPEN_SIZING -> stringTranslator.get("xlsx_bulk_uploader.open_sizing_selling_method")
        }.trim()
    }
}
