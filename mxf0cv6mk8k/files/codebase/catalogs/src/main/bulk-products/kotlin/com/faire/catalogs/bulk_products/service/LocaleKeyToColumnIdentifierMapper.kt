package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_DANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_DUTCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_GERMAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ITALIAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_PORTUGUESE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_SPANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_SWEDISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_DANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_DUTCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_GERMAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ITALIAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_PORTUGUESE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_SPANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_SWEDISH
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language.DAN
import com.faire.proto.languages.Language.DEU
import com.faire.proto.languages.Language.ENG
import com.faire.proto.languages.Language.FRA
import com.faire.proto.languages.Language.GIBBERISH
import com.faire.proto.languages.Language.ITA
import com.faire.proto.languages.Language.LANGUAGE_UNKNOWN
import com.faire.proto.languages.Language.NLD
import com.faire.proto.languages.Language.NOR
import com.faire.proto.languages.Language.POL
import com.faire.proto.languages.Language.POR
import com.faire.proto.languages.Language.RAW
import com.faire.proto.languages.Language.SPA
import com.faire.proto.languages.Language.STRING_ID
import com.faire.proto.languages.Language.SWE

internal object LocaleKeyToColumnIdentifierMapper {
    fun mapFromLocaleKeyToProductNameColumnIdentifier(localeKey: LocaleKey): ProductColumnIdentifier? {
        return when (localeKey.language) {
            ENG -> PRODUCT_NAME_ENGLISH
            FRA -> PRODUCT_NAME_FRENCH
            DEU -> PRODUCT_NAME_GERMAN
            ITA -> PRODUCT_NAME_ITALIAN
            SPA -> PRODUCT_NAME_SPANISH
            NLD -> PRODUCT_NAME_DUTCH
            POR -> PRODUCT_NAME_PORTUGUESE
            SWE -> PRODUCT_NAME_SWEDISH
            DAN -> PRODUCT_NAME_DANISH
            POL -> PRODUCT_NAME_POLISH
            NOR, LANGUAGE_UNKNOWN, GIBBERISH, STRING_ID, RAW -> null
        }
    }

    fun mapFromLocaleKeyToProductDescriptionColumnIdentifier(localeKey: LocaleKey): ProductColumnIdentifier? {
        return when (localeKey.language) {
            ENG -> PRODUCT_DESCRIPTION_ENGLISH
            FRA -> PRODUCT_DESCRIPTION_FRENCH
            DEU -> PRODUCT_DESCRIPTION_GERMAN
            ITA -> PRODUCT_DESCRIPTION_ITALIAN
            SPA -> PRODUCT_DESCRIPTION_SPANISH
            NLD -> PRODUCT_DESCRIPTION_DUTCH
            POR -> PRODUCT_DESCRIPTION_PORTUGUESE
            SWE -> PRODUCT_DESCRIPTION_SWEDISH
            DAN -> PRODUCT_DESCRIPTION_DANISH
            POL -> PRODUCT_DESCRIPTION_POLISH
            NOR, LANGUAGE_UNKNOWN, GIBBERISH, STRING_ID, RAW -> null
        }
    }
}
