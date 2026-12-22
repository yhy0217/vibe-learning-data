package com.faire.catalogs.persistence.bulk_editor.queries

import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditorView
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditorViewTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_EDITOR_VIEW
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object BulkEditorViewQueries : EntityWithTokenQueries<DbBulkEditorView, BULK_EDITOR_VIEW>(DbBulkEditorView::class.java) {
    fun findAllByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbBulkEditorView> {
        return session.createYawnCriteria(DbBulkEditorViewTable) { view ->
            addEq(view.brandToken, brandToken)
        }.list()
    }

    fun existsForBrandByName(
        session: ReadSession,
        brandToken: Token<BRAND>,
        name: String,
    ): Boolean {
        return session.createYawnCriteria(DbBulkEditorViewTable) { view ->
            addEq(view.brandToken, brandToken)
            addEq(view.name, name)
        }.exists()
    }

    fun countByBrandToken(session: ReadSession, brandToken: Token<BRAND>): Long {
        return session.createYawnCriteria(DbBulkEditorViewTable) { view ->
            addEq(view.brandToken, brandToken)
        }.rowCount()
    }

    fun existsForBrandByColumnKeys(
        session: ReadSession,
        brandToken: Token<BRAND>,
        columnKeys: Set<String>,
        excludeToken: Token<BULK_EDITOR_VIEW>? = null,
    ): Boolean {
        return findAllByBrandToken(session, brandToken)
            .filter { excludeToken == null || it.token != excludeToken }
            .any { it.columnKeys == columnKeys }
    }
}
