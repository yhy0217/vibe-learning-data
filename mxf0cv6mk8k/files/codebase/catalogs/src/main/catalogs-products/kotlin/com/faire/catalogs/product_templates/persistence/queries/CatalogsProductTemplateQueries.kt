package com.faire.catalogs.product_templates.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductTemplate
import com.faire.catalogs.persistence.entities.DbCatalogProductTemplateTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_TEMPLATE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object CatalogsProductTemplateQueries :
    EntityWithTokenQueries<DbCatalogProductTemplate, PRODUCT_TEMPLATE>(DbCatalogProductTemplate::class.java) {
    fun findByBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        includeDeleted: Boolean = false,
    ): List<DbCatalogProductTemplate> {
        return session.createYawnCriteria(DbCatalogProductTemplateTable) { productTemplates ->
            addEq(productTemplates.brandToken, brandToken)
            if (!includeDeleted) {
                addEq(productTemplates.deleted, false)
            }
            orderAsc(productTemplates.name)
        }.list()
    }

    fun singleOrNullByNameLower(
        session: ReadSession,
        brandToken: Token<BRAND>,
        nameLower: String,
        includeDeleted: Boolean = false,
    ): DbCatalogProductTemplate? {
        return session.createYawnCriteria(DbCatalogProductTemplateTable) { productTemplates ->
            addEq(productTemplates.brandToken, brandToken)
            addEq(productTemplates.nameLower, nameLower)
            if (!includeDeleted) {
                addEq(productTemplates.deleted, false)
            }
        }.uniqueResult()
    }
}
