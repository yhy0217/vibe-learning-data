package com.faire.catalogs.persistence.replicated.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogPreorderSyncClassifiedProductOption
import com.faire.catalogs.persistence.replicated.entities.DbCatalogPreorderSyncClassifiedProductOptionTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

private const val FIND_BY_TOKENS_CHUNK_SIZE = 100

@TagProductArea(ProductArea.PREORDERS)
object PreorderSyncClassifiedProductOptionQueries :
    EntityQueries<DbCatalogPreorderSyncClassifiedProductOption>(DbCatalogPreorderSyncClassifiedProductOption::class.java) {
    fun findByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogPreorderSyncClassifiedProductOption> {
        return productOptionTokens.chunked(FIND_BY_TOKENS_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbCatalogPreorderSyncClassifiedProductOptionTable) { options ->
                addIn(options.productOptionToken, chunk)
            }.list()
        }
    }
}
