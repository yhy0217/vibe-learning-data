package com.faire.catalogs.bulk_products.queries

import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatusTable
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.replicated.DbCatalogBrandTable
import com.faire.catalogs.persistence.replicated.entities.DbCatalogUser
import com.faire.catalogs.persistence.replicated.entities.DbCatalogUserTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

object CatalogsProductCsvQueries :
    EntityQueries<DbCatalogsProductCsvImportJobStatus>(DbCatalogsProductCsvImportJobStatus::class.java) {
    fun findJobStatusByFileName(session: ReadSession, fileName: String): DbCatalogsProductCsvImportJobStatus? {
        return session.createYawnCriteria(DbCatalogsProductCsvImportJobStatusTable) { statuses ->
            addEq(statuses.fileName, fileName)
        }.uniqueResult()
    }

    fun existsJobStatusForFileName(session: ReadSession, fileName: String): Boolean {
        return session.createYawnCriteria(DbCatalogsProductCsvImportJobStatusTable) { statuses ->
            addEq(statuses.fileName, fileName)
        }.exists()
    }

    fun findBrandTokenById(session: ReadSession, brandId: Id<DbCatalogBrand>): Token<BRAND> {
        return session.createYawnProjectedCriteria(DbCatalogBrandTable) { brands ->
            addEq(brands.id, brandId)
            project(brands.token)
        }.uniqueResult()!!
    }

    fun findUserTokenById(session: ReadSession, userId: Id<DbCatalogUser>): Token<USER> {
        return session.createYawnProjectedCriteria(DbCatalogUserTable) { users ->
            addEq(users.id, userId)
            project(users.token)
        }.uniqueResult()!!
    }
}
