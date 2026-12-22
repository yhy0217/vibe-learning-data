@file:TagProductArea(ProductArea.PRODUCT_IMAGE_MANAGEMENT)

package com.faire.catalogs.persistence.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.CatalogsImageParentQueries
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.entity_version.child_entity.ParentEntityVersion
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.ReadSession
import kotlin.reflect.KClass

/**
 * Finds the products and options that use an image by reading only their tokens and versions, so bumping them does
 * not load the full entities.
 */
internal class ProjectedImageParentFinder private constructor(
    override val entityClass: KClass<DbDisplayableEntity<DbImageEntity>>,
    private val findParentVersions: (ReadSession, Set<Token<IMAGE>>) -> Set<ParentEntityVersion<*>>,
) : DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity> {

    override fun findParentVersionsByImage(session: ReadSession, image: DbImageEntity): Set<ParentEntityVersion<*>> {
        return findParentVersionsByImageTokens(session, setOf(image.token))
    }

    /** Does what [findParentVersionsByImage] does for all of [imageTokens], with the same number of queries as one. */
    fun findParentVersionsByImageTokens(
        session: ReadSession,
        imageTokens: Set<Token<IMAGE>>,
    ): Set<ParentEntityVersion<*>> {
        return findParentVersions(session, imageTokens)
    }

    companion object {
        /**
         * Throws for any other displayable class so that adding one to catalogs fails at injector creation instead of
         * leaving its images unable to bump it.
         */
        fun create(entityClass: KClass<DbDisplayableEntity<DbImageEntity>>): ProjectedImageParentFinder {
            val displayableClass: KClass<*> = entityClass
            val findParentVersions: (ReadSession, Set<Token<IMAGE>>) -> Set<ParentEntityVersion<*>> =
                when (displayableClass) {
                    DbCatalogProduct::class -> ::findProductImageParents
                    DbCatalogProductOption::class -> ::findOptionImageParents
                    else -> error("No projected image parent lookup for ${displayableClass.simpleName}")
                }
            return ProjectedImageParentFinder(entityClass, findParentVersions)
        }

        private fun findProductImageParents(
            session: ReadSession,
            imageTokens: Set<Token<IMAGE>>,
        ): Set<ParentEntityVersion<*>> {
            return CatalogsImageParentQueries.findProductVersionsByImageTokens(session, imageTokens)
                .mapToSet { (token, version) -> productVersion(token, version) }
        }

        /**
         * Includes each option's product because bumping by token in
         * [com.faire.entity_version.child_entity.ParentEntityUpdater.bumpParentVersionForChildUpdateAsync] does not
         * queue the option's parents. Without it, the product would only be bumped once the option's own bump job runs,
         * a throttle window later than the old load-and-bump path.
         */
        private fun findOptionImageParents(
            session: ReadSession,
            imageTokens: Set<Token<IMAGE>>,
        ): Set<ParentEntityVersion<*>> {
            val options = CatalogsImageParentQueries.findOptionVersionsByImageTokens(session, imageTokens)
            val products = CatalogsImageParentQueries.findProductVersionsByTokens(
                session = session,
                productTokens = options.mapToSet { it.productToken },
            )
            val optionVersions: Set<ParentEntityVersion<*>> = options.mapToSet { option ->
                ParentEntityVersion(DbCatalogProductOption::class, option.token, option.version)
            }
            return optionVersions + products.mapToSet { (token, version) -> productVersion(token, version) }
        }

        private fun productVersion(token: Token<PRODUCT>, version: Long): ParentEntityVersion<PRODUCT> {
            return ParentEntityVersion(DbCatalogProduct::class, token, version)
        }
    }
}
