package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.nullIfEmpty
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections

internal object ProductOptionLocalizedVariationFieldsQueries {
    fun getStyleNameByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        return session.createYawnProjectedCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
            addIn(fields.cid.productOptionToken, productOptionTokens)
            addEq(fields.cid.localeId, LocaleKey.ENGLISH)

            project(YawnProjections.pair(fields.cid.productOptionToken, fields.styleName))
        }.list().toMap().mapValues { it.value.nullIfEmpty() }
    }
}
