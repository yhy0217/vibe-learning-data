package com.faire.layout.retailers.category

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbRetailerAudienceTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.retailers.category.RetailerCategoryProvider
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRetailerCategoryDataLoader @Inject constructor(
    private val transactor: Transactor,
) : RetailerCategoryProvider.DataLoader {
    @YawnProjection
    internal data class QueryResult(
        val retailerToken: Token<RETAILER>,
        val category: RetailerAudienceInfo.RetailerCategory,
    )

    override fun loadCategoryByTokenMappingInSession(
        session: ReadSession,
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, RetailerAudienceInfo.RetailerCategory> {
        if (retailerTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbRetailerAudienceTable) { retailerAudiences ->
            addIn(retailerAudiences.token, retailerTokens)
            project(
                LayoutRetailerCategoryDataLoader_QueryResultProjection.create(
                    retailerToken = retailerAudiences.token,
                    category = retailerAudiences.faireInferredCategory,
                ),
            )
        }.list().associate { it.retailerToken to it.category }
    }

    override fun loadCategoryByTokenMapping(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, RetailerAudienceInfo.RetailerCategory> {
        if (retailerTokens.isEmpty()) return mapOf()
        return transactor.callReplicaReadOnly { session ->
            loadCategoryByTokenMappingInSession(
                session = session,
                retailerTokens = retailerTokens,
            )
        }
    }
}
