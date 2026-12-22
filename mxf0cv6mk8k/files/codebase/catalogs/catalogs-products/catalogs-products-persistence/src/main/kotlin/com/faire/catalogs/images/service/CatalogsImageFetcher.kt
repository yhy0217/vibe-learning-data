package com.faire.catalogs.images.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage.Companion.asServiceEntity
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.core.cache.WireAdapter
import com.faire.persistence.DbImageEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.retailers.internal_service.InternalImage
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CatalogsImageFetcher @Inject internal constructor(
    private val wireAdapter: WireAdapter,
) {
    fun findByTokenOrNull(session: ReadSession, token: Token<IMAGE>): DbImageEntity? {
        return ImageQueries.findByTokenOrNull(session, token)
    }

    fun findByTokens(session: ReadSession, tokens: Collection<Token<IMAGE>>): List<DbCatalogImage> {
        return ImageQueries.findByTokens(session, tokens)
    }

    @Trace
    fun wire(session: ReadSession, images: Collection<DbImageEntity>): List<Image> {
        return images.map { wireAdapter.toWire(it.asServiceEntity()) }
    }

    @Trace
    fun toInternalImages(
        session: ReadSession,
        images: Collection<DbImageEntity>,
    ): List<InternalImage> {
        return images.map { it.asServiceEntity().toInternalImage() }
    }

    fun getProductAndOptionImageTokensForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Set<Token<IMAGE>> {
        val productImageTokens = session.createYawnProjectedCriteria(
            DbCatalogProductTable,
        ) { products ->
            val images = join(products.images)
            addEq(products.brandToken, brandToken)
            addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            project(images.token)
        }.list()

        val productOptionImageTokens = session.createYawnProjectedCriteria(
            DbCatalogProductOptionTable,
        ) { options ->
            val products = join(options.product)
            val images = join(options.images)
            addEq(options.brandToken, brandToken)
            addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            addNotEq(options.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            project(images.token)
        }.list()
        return (productImageTokens + productOptionImageTokens).toSet()
    }
}
