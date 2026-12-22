package com.faire.prepack

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.getAllIfPresent
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

@TagProductArea(ProductArea.PREPACKS)
internal object MutableProductCollectionLocalizedDataQueries {
    fun getAllByTokenAndLocale(
        session: ReadSession,
        keys: Set<Pair<Token<PREPACK>, LocaleKey>>,
    ): Map<Pair<Token<PREPACK>, LocaleKey>, DbBackendProductCollection.DbLocalizedData> {
        val productCollectionIdsByToken = ProductCollectionQueries
            .findExistingIdsByTokens(session, keys.mapToSet { it.first })

        val tokensById = productCollectionIdsByToken.entries.associateBy({ it.value }, { it.key })

        @Suppress("UNCHECKED_CAST")
        val productCollectionIds = tokensById.keys as Collection<Id<DbBackendProductCollection>>

        val entities = session.createYawnCriteria(DbBackendProductCollection_DbLocalizedDataTable) { localizedData ->
            addIn(localizedData.productCollection, productCollectionIds)
            addIn(localizedData.localeId, keys.mapToSet { it.second.toLocaleId() })
        }.list()
        return entities.associateBy { tokensById.getValue(it.productCollection.id) to it.localeKey }
            .getAllIfPresent(keys)
    }
}
