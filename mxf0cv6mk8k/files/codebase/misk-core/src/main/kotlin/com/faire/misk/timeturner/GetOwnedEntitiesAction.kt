package com.faire.misk.timeturner

import com.faire.common.filterNotNullValues
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.timeturner.GetOwnedEntitiesRequest
import com.faire.core.timeturner.GetOwnedEntitiesResponse
import com.faire.core.timeturner.TimeTurnerGetOwnedEntitiesBlockingServer
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.DbEntity
import com.faire.persistence.ServiceOwnedEntity
import com.faire.persistence.TableNameRefFetcher
import com.faire.persistence.TokenTypeResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import javax.persistence.Column
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.Table

@Singleton
@TagProductArea(ProductArea.TIME_TURNER)
internal class GetOwnedEntitiesAction @Inject constructor(
    private val entities: Set<Class<out DbEntity>>,
    private val tokenTypeResolver: TokenTypeResolver,
) : WebAction, TimeTurnerGetOwnedEntitiesBlockingServer {
    @BackendAccess
    @LogRequest
    override fun GetOwnedEntities(request: GetOwnedEntitiesRequest): GetOwnedEntitiesResponse {
        // Get all the logged entities
        val tableNames = entities
            .filter { entity -> entity.annotations.singleOrNull { it is ServiceOwnedEntity } != null }
            .map { entity -> (entity.annotations.single { it is Table } as Table).name }

        return GetOwnedEntitiesResponse(
            tableNameToEntityInfo = tableNames.associateWith { tableName ->
                val tokenType = tokenTypeResolver.resolveTypeByTableName(tableName)
                val klass = tokenType?.let { tokenTypeResolver.resolveDbEntityClass(it) }
                val columns = klass?.declaredFields
                    ?.filter { field ->
                        field.annotations.singleOrNull { it is Column } != null ||
                            field.annotations.singleOrNull { it is JoinColumn } != null ||
                            field.annotations.singleOrNull { it is JoinTable } != null
                    }
                    ?.map { it.name }

                val columnNameToTableRef = columns?.associateWith { TableNameRefFetcher.getTableNameRef(klass, it) }
                val simpleName = klass?.simpleName
                GetOwnedEntitiesResponse.EntityInfo(
                    tokenType = tokenType?.protoType,
                    dbEntityName = simpleName,
                    columnNameToTableName = columnNameToTableRef?.filterNotNullValues() ?: mapOf(),
                )
            },
        )
    }
}
