package com.faire.catalogs.brand_product_tags.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTag
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelationTable
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.listWithTotalResults
import com.faire.yawn.Yawn
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryOrder
import org.hibernate.criterion.MatchMode

object CatalogsBrandProductTagQueries :
    EntityWithTokenQueries<DbCatalogBrandProductTag, BRAND_PRODUCT_TAG>(DbCatalogBrandProductTag::class.java) {
    fun findBrandProductTagByName(
        session: ReadSession,
        brandToken: Token<BRAND>,
        tagName: String,
        includeDeleted: Boolean = false,
    ): DbCatalogBrandProductTag? {
        return session.createYawnCriteria(DbCatalogBrandProductTagTable) { brandProductTags ->
            addEq(brandProductTags.brandToken, brandToken)
            addEq(brandProductTags.nameLower, tagName.lowercase())
            if (!includeDeleted) {
                addEq(brandProductTags.deleted, false)
            }
        }.uniqueResult()
    }

    fun findBrandProductTagsPaginated(
        session: ReadSession,
        brandToken: Token<BRAND>,
        page: Int,
        pageSize: Int,
        query: String?,
        excludeProduct: Token<PRODUCT>?,
        includeDeleted: Boolean = false,
    ): QueryResultWithTotalCount<DbCatalogBrandProductTag> {
        val excludedTagTokens = excludeProduct?.let { productToken ->
            Yawn.createProjectedDetachedCriteria(DbCatalogBrandProductTagRelationTable) { relations ->
                addEq(relations.cid.productToken, productToken)
                addEq(relations.deleted, false)
                project(relations.cid.brandProductTagToken)
            }
        }

        return session.createYawnCriteria(DbCatalogBrandProductTagTable) { brandProductTags ->
            addEq(brandProductTags.brandToken, brandToken)
            if (excludedTagTokens != null) {
                addNotIn(brandProductTags.token, excludedTagTokens)
            }
            if (query != null) {
                addILike(brandProductTags.name, query, MatchMode.ANYWHERE)
            }
            if (!includeDeleted) {
                addEq(brandProductTags.deleted, false)
            }
        }.listWithTotalResults(
            page = Page(PageNumber.oneIndexed(page), pageSize),
            orders = listOf({ YawnQueryOrder.asc(name) }),
            uniqueColumn = { token },
        )
    }

    fun findAssociatedBrandProductTags(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        includeDeleted: Boolean = false,
    ): List<DbCatalogBrandProductTag> {
        return session.createYawnProjectedCriteria(DbCatalogBrandProductTagRelationTable) { relations ->
            val brandProductTags = join(relations.brandProductTag)
            addEq(brandProductTags.brandToken, brandToken)
            addEq(relations.cid.productToken, productToken)
            if (!includeDeleted) {
                addEq(relations.deleted, false)
            }
            orderAsc(brandProductTags.name)
            project(relations.brandProductTag)
        }.list()
    }

    fun findAssociatedBrandProductTagsForProducts(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
        includeDeleted: Boolean = false,
    ): Map<Token<PRODUCT>, List<DbCatalogBrandProductTag>> {
        return session.createYawnProjectedCriteria(DbCatalogBrandProductTagRelationTable) { relations ->
            val brandProductTags = join(relations.brandProductTag)
            addIn(relations.cid.productToken, productTokens)
            if (!includeDeleted) {
                addEq(relations.deleted, false)
            }
            orderAsc(brandProductTags.name)
            project(YawnProjections.pair(relations.cid.productToken, relations.brandProductTag))
        }.list()
            .groupBy(
                keySelector = { it.first },
                valueTransform = { it.second },
            )
    }
}
