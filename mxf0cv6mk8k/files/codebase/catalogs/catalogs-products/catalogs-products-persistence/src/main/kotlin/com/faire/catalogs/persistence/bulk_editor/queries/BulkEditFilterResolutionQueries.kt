package com.faire.catalogs.persistence.bulk_editor.queries

import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditFilterResolution
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditFilterResolutionTable
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object BulkEditFilterResolutionQueries {
    fun findByBatchOperationToken(
        session: ReadSession,
        batchOperationToken: Token<BATCH_OPERATION>,
    ): DbBulkEditFilterResolution? {
        return session.createYawnCriteria(DbBulkEditFilterResolutionTable) { row ->
            addEq(row.batchOperationToken, batchOperationToken)
        }.uniqueResult()
    }
}
