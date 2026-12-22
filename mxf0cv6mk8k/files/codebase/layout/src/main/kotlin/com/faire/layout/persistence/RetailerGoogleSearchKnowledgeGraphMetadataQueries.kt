package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

/**
 * Queries for [DbRetailerGoogleSearchKnowledgeGraphMetadata] in Layout.
 */
internal object RetailerGoogleSearchKnowledgeGraphMetadataQueries :
    EntityQueries<DbRetailerGoogleSearchKnowledgeGraphMetadata>(DbRetailerGoogleSearchKnowledgeGraphMetadata::class.java) {
    fun getLastMetadataTypeForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): String? {
        return session.createYawnProjectedCriteria(DbRetailerGoogleSearchKnowledgeGraphMetadataTable) { metadata ->
            addEq(metadata.retailerToken, retailerToken)
            project(metadata.type)
        }.maxBy { lastSearchedAt }
    }
}
