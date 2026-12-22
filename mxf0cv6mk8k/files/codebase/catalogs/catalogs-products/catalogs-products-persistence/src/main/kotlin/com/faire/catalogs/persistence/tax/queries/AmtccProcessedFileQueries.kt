package com.faire.catalogs.persistence.tax.queries

import com.faire.catalogs.persistence.tax.entities.DbAmtccProcessedFileTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object AmtccProcessedFileQueries {
    fun existsByFilename(session: ReadSession, filename: String): Boolean {
        return session.createYawnCriteria(DbAmtccProcessedFileTable) { t ->
            addEq(t.filename, filename)
        }.uniqueResult() != null
    }
}
