package com.faire.vendor.ups

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object UpsSftpProcessedFileQueries {
    fun lastByType(
        session: ReadSession,
        type: DbUpsSftpProcessedFile.Type,
    ): DbUpsSftpProcessedFile? {
        return session.createYawnCriteria(DbUpsSftpProcessedFileTable) { upsSftpProcessedFiles ->
            addEq(upsSftpProcessedFiles.type, type)
            orderDesc(upsSftpProcessedFiles.name)
        }
            .maxResults(1)
            .list()
            .singleOrNull()
    }
}
