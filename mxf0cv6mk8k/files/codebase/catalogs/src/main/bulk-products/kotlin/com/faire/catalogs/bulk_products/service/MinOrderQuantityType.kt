package com.faire.catalogs.bulk_products.service

import com.faire.localization.StringTranslator

internal enum class MinOrderQuantityType {
    CASE_PACK,
    OPEN_PACK,
    ;

    companion object {
        fun from(value: String, stringTranslator: StringTranslator): MinOrderQuantityType? {
            return entries.singleOrNull { getLocalizedEnumValue(it, stringTranslator).equals(value, ignoreCase = true) }
        }

        fun toLocalizedString(value: MinOrderQuantityType, stringTranslator: StringTranslator): String {
            return getLocalizedEnumValue(value, stringTranslator)
        }

        private fun getLocalizedEnumValue(
            type: MinOrderQuantityType,
            stringTranslator: StringTranslator,
        ): String = when (type) {
            CASE_PACK -> stringTranslator.get("xlsx_bulk_uploader.case_pack_moq_type")
            OPEN_PACK -> stringTranslator.get("xlsx_bulk_uploader.open_sizing_moq_type")
        }
    }
}
