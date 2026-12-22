package com.faire.catalogs.product_option_3d_models.persistence.queries

import com.faire.catalogs.product_option_3d_models.persistence.entities.DbProductOption3dModel
import com.faire.catalogs.product_option_3d_models.persistence.entities.DbProductOption3dModelTable
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelState
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnLockMode

object ProductOption3dModelQueries :
    EntityWithTokenQueries<DbProductOption3dModel, PRODUCT_OPTION_3D_MODEL>(DbProductOption3dModel::class.java) {

    fun singleOrNullByProductOptionTokenForUpdate(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbProductOption3dModel? {
        return session.createYawnCriteria(DbProductOption3dModelTable) { models ->
            addEq(models.productOptionToken, productOptionToken)
            addEq(models.isDeleted, false)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .uniqueResult()
    }

    fun findByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        maxResults: Int,
    ): List<DbProductOption3dModel> {
        return session.createYawnCriteria(DbProductOption3dModelTable) { models ->
            addEq(models.productToken, productToken)
            addEq(models.isDeleted, false)
            orderAsc(models.createdAt)
        }.maxResults(maxResults).list()
    }

    fun singleOrNullPublishedByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbProductOption3dModel? {
        return session.createYawnCriteria(DbProductOption3dModelTable) { models ->
            addEq(models.productOptionToken, productOptionToken)
            addEq(models.isDeleted, false)
            addEq(models.state, ProductOption3dModelState.PUBLISHED)
        }.uniqueResult()
    }
}
