package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValueTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection

object ProductTaxonomyAttributeQueries : EntityQueries<DbCatalogProductTaxonomyAttributeValue>(
    DbCatalogProductTaxonomyAttributeValue::class.java,
) {
    fun findUndeletedByIds(
        session: ReadSession,
        ids: Collection<Id<DbCatalogProductTaxonomyAttributeValue>>,
    ): List<DbCatalogProductTaxonomyAttributeValue> {
        if (ids.isEmpty()) {
            return listOf()
        }

        return session.createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { taxAttrValues ->
            addIn(taxAttrValues.id, ids)
            addEq(taxAttrValues.deleted, false)
        }.list()
    }

    /**
     * Taxonomy type is filtered by the caller ([ProductQueries.filterTokensByTaxonomyType]), not here:
     * joining `products` in SQL caused unbounded scans to fill a page.
     */
    fun findIdsAndProductTokensByAttributeFiltersPaginated(
        session: ReadSession,
        taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>?,
        lastIdFromPreviousPage: Id<DbCatalogProductTaxonomyAttributeValue>?,
        scanSize: Int,
    ): List<IdAndProductToken> {
        require(taxonomyAttributeValueToken != null || taxonomyAttributeToken != null) {
            "At least one of taxonomyAttributeValueToken or taxonomyAttributeToken must be provided " +
                "to avoid a full table scan."
        }

        return session.createYawnProjectedCriteria(DbCatalogProductTaxonomyAttributeValueTable) { taxAttrValues ->
            if (taxonomyAttributeValueToken != null) {
                addEq(taxAttrValues.taxonomyAttributeValueToken, taxonomyAttributeValueToken)
            }

            if (taxonomyAttributeToken != null) {
                addEq(taxAttrValues.taxonomyAttributeToken, taxonomyAttributeToken)
            }

            addEq(taxAttrValues.deleted, false)

            if (lastIdFromPreviousPage != null) {
                addGt(taxAttrValues.id, lastIdFromPreviousPage)
            }

            orderAsc(taxAttrValues.id)
            project(
                ProductTaxonomyAttributeQueries_IdAndProductTokenProjection.create(
                    id = taxAttrValues.id,
                    productToken = taxAttrValues.productToken,
                ),
            )
        }
            .maxResults(scanSize)
            .list()
    }

    @YawnProjection
    data class IdAndProductToken(
        val id: Id<DbCatalogProductTaxonomyAttributeValue>,
        val productToken: Token<PRODUCT>,
    )
}
