package com.faire.carts

import com.faire.api.ApiException
import com.faire.carts.persistence.DbBrandTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.persistence.DbProductTable
import com.faire.carts.persistence.DbRetailerTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.event.GetReplicatedEntitiesServiceRequest
import com.faire.core.event.GetReplicatedEntitiesServiceResponse
import com.faire.core.event.ReplicatedEntityServiceResponse
import com.faire.misk.event.ReplicatedEntitiesService
import com.faire.persistence.DbEntity
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.YawnEntityTableDef
import com.faire.yawn.YawnTableDef
import com.faire.yawn.YawnTableRef
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Carts implementation of [ReplicatedEntitiesService] to check if products and retailers are replicated from source
 * to carts database.
 */
@Singleton
class CartsReplicatedEntitiesService @Inject internal constructor(
    private val transactor: Transactor,
) : ReplicatedEntitiesService {

    override fun getReplicatedEntities(
        request: GetReplicatedEntitiesServiceRequest,
    ): GetReplicatedEntitiesServiceResponse {
        val tokensByType = request.entityTokens.groupBy { it.toToken<Any>().type() }
        val entitiesResponse = tokensByType.keys.flatMap { tokenType ->
            when (tokenType) {
                TokenType.RETAILER -> findEntities(
                    tableRef = DbRetailerTable,
                    entitiesToFind = tokensByType.getValue(tokenType).map { it.toToken<RETAILER>() },
                    tokenColumn = { token },
                    sourceVersionColumn = { sourceVersion },
                )
                TokenType.PRODUCT -> findEntities(
                    tableRef = DbProductTable,
                    entitiesToFind = tokensByType.getValue(tokenType).map { it.toToken<PRODUCT>() },
                    tokenColumn = { token },
                    sourceVersionColumn = { sourceVersion },
                )
                TokenType.PRODUCT_OPTION -> findEntities(
                    tableRef = DbProductOptionTable,
                    entitiesToFind = tokensByType.getValue(tokenType).map { it.toToken<PRODUCT_OPTION>() },
                    tokenColumn = { token },
                    sourceVersionColumn = { sourceVersion },
                )
                TokenType.BRAND -> findEntities(
                    tableRef = DbBrandTable,
                    entitiesToFind = tokensByType.getValue(tokenType).map { it.toToken<BRAND>() },
                    tokenColumn = { token },
                    sourceVersionColumn = { sourceVersion },
                )
                else -> throw ApiException.badRequest("Replication check does not support $tokenType")
            }
        }

        return GetReplicatedEntitiesServiceResponse(entitiesResponse = entitiesResponse)
    }

    private fun <T : DbEntity, Y, DEF : YawnEntityTableDef<T, T>> findEntities(
        tableRef: YawnTableRef<T, DEF>,
        entitiesToFind: List<Token<Y>>,
        tokenColumn: DEF.() -> YawnTableDef<T, T>.ColumnDef<Token<Y>>,
        sourceVersionColumn: DEF.() -> YawnTableDef<T, T>.ColumnDef<Long>,
    ): List<ReplicatedEntityServiceResponse> {
        return transactor.callReplicaReadOnly { session ->
            val entitiesFound = session.createYawnProjectedCriteria(tableRef) { entities ->
                addIn(entities.tokenColumn(), entitiesToFind)
                project(YawnProjections.pair(entities.tokenColumn(), entities.sourceVersionColumn()))
            }.list().associateBy({ it.first.id }, { it.second })

            entitiesFound.mapNotNull { entry ->
                ReplicatedEntityServiceResponse(entityToken = entry.key, sourceVersion = entry.value)
            }
        }
    }
}
