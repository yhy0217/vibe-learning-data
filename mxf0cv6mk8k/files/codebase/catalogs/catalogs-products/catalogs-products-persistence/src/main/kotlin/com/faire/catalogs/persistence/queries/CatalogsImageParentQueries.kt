package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductImageJoinTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionImageJoinTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.Yawn
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryOrder

private const val IMAGE_PARENT_PAGE_SIZE = 1_000

/**
 * Every query reads all pages because each result is a parent that must be bumped. Stopping at a row limit would
 * leave the remaining parents at stale versions.
 */
object CatalogsImageParentQueries {
    fun findProductVersionsByImageTokens(
        session: ReadSession,
        imageTokens: Set<Token<IMAGE>>,
        pageSize: Int = IMAGE_PARENT_PAGE_SIZE,
    ): List<Pair<Token<PRODUCT>, Long>> {
        if (imageTokens.isEmpty()) return listOf()
        val productTokens = Yawn.createProjectedDetachedCriteria(DbCatalogProductImageJoinTable) { joins ->
            addIn(joins.cid.imageToken, imageTokens)
            project(joins.cid.productToken)
        }
        return buildList {
            session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                addIn(products.token, productTokens)
                project(YawnProjections.pair(products.token, products.version))
            }.doPaginated(pageSize = pageSize, orders = listOf { YawnQueryOrder.asc(token) }) { addAll(it) }
        }
    }

    fun findProductVersionsByTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
        pageSize: Int = IMAGE_PARENT_PAGE_SIZE,
    ): List<Pair<Token<PRODUCT>, Long>> {
        if (productTokens.isEmpty()) return listOf()
        return buildList {
            session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                addIn(products.token, productTokens)
                project(YawnProjections.pair(products.token, products.version))
            }.doPaginated(pageSize = pageSize, orders = listOf { YawnQueryOrder.asc(token) }) { addAll(it) }
        }
    }

    fun findOptionVersionsByImageTokens(
        session: ReadSession,
        imageTokens: Set<Token<IMAGE>>,
        pageSize: Int = IMAGE_PARENT_PAGE_SIZE,
    ): List<OptionVersion> {
        if (imageTokens.isEmpty()) return listOf()
        val optionTokens = Yawn.createProjectedDetachedCriteria(DbCatalogProductOptionImageJoinTable) { joins ->
            addIn(joins.cid.imageToken, imageTokens)
            project(joins.cid.productOptionToken)
        }
        return buildList {
            session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
                addIn(options.token, optionTokens)
                project(
                    CatalogsImageParentQueries_OptionVersionProjection.create(
                        token = options.token,
                        version = options.version,
                        productToken = options.productToken,
                    ),
                )
            }.doPaginated(pageSize = pageSize, orders = listOf { YawnQueryOrder.asc(token) }) { addAll(it) }
        }
    }

    @YawnProjection
    data class OptionVersion(
        val token: Token<PRODUCT_OPTION>,
        val version: Long,
        val productToken: Token<PRODUCT>,
    )
}
