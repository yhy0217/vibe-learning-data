@file:TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)

package com.faire.catalogs.brand_product_tags.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.catalogs.brand_product_tags.persistence.queries.CatalogsBrandProductTagQueries
import com.faire.catalogs.brand_product_tags.persistence.queries.CatalogsBrandProductTagRelationQueries
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTag
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelation
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.settings.BrandProductTagSettings.MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandProductTag
import com.faire.proto.data.GetBrandProductTagsForProductsResponse
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This class manages the brand product tag lifecycle
 */
@Singleton
internal class BrandProductTagManager @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productFetcher: CatalogProductFetcher,
    private val dbBrandProductTagFactory: DbCatalogBrandProductTag.Factory,
    private val dbBrandProductTagRelationFactor: DbCatalogBrandProductTagRelation.Factory,
    private val settings: Settings,
) {
    fun createBrandProductTag(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        tagNames: List<String>,
    ): List<BrandProductTag> {
        BrandProductTagNameValidator.requireValidNames(tagNames)

        return tagNames.distinctBy { it.lowercase() }.map { tagName ->
            transactor.callPrimary { session ->
                createBrandProductTagInSession(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    tagName = tagName,
                )
            }
        }
    }

    fun getAllBrandProductTags(
        brandToken: Token<BRAND>,
        page: Int,
        pageSize: Int,
        query: String?,
        excludeProduct: Token<PRODUCT>? = null,
    ): QueryResultWithTotalCount<BrandProductTag> {
        requireRequest(query == null || query.isNotBlank()) {
            "Query must not be blank"
        }

        return transactor.callPrimaryReadOnly { session ->
            val queryResult = findBrandProductTagsPaginated(
                session = session,
                brandToken = brandToken,
                page = page,
                pageSize = pageSize,
                query = query,
                excludeProduct = excludeProduct,
            )

            QueryResultWithTotalCount(
                totalCount = queryResult.totalCount,
                results = queryResult.results.map { wireAdapter.toWire(it) },
            )
        }
    }

    fun getAssociatedBrandProductTags(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): List<BrandProductTag> {
        return transactor.callPrimaryReadOnly { session ->
            findAssociatedBrandProductTags(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
            ).map { wireAdapter.toWire(it) }
        }
    }

    fun getBrandProductTagsForProducts(
        productTokens: List<Token<PRODUCT>>,
    ): List<GetBrandProductTagsForProductsResponse.ProductTokenAndTags> {
        return transactor.callPrimaryReadOnly { session ->
            findAssociatedBrandProductTagsForProducts(
                session = session,
                productTokens = productTokens,
            ).map { (dbBrandProductTags, productToken) ->
                GetBrandProductTagsForProductsResponse.ProductTokenAndTags(
                    productToken = productToken.id,
                    tags = dbBrandProductTags.map { wireAdapter.toWire(it) },
                )
            }
        }
    }

    fun deleteBrandProductTag(
        productToken: Token<PRODUCT>,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
    ) {
        return transactor.callPrimary { session ->
            deleteBrandProductTagInSession(
                session = session,
                productToken = productToken,
                brandProductTagToken = brandProductTagToken,
            )
        }
    }

    /**
     * Ensures [DbCatalogBrandProductTag] rows exist for [tagNames] on [brandToken]. Does not create product relations.
     * Used to avoid concurrent tag creation when many products in a batch reference the same new tag name.
     */
    fun ensureBrandProductTagsExist(
        brandToken: Token<BRAND>,
        tagNames: Set<String>,
    ) {
        if (tagNames.isEmpty()) {
            return
        }

        BrandProductTagNameValidator.requireValidNames(tagNames)

        transactor.callPrimary { session ->
            for (tagName in tagNames) {
                findOrCreateBrandProductTagInSession(
                    session = session,
                    brandToken = brandToken,
                    tagName = tagName,
                )
            }
        }
    }

    /**
     * Sets the brand product tags for a product. If a [DbCatalogBrandProductTag] or [DbCatalogBrandProductTagRelation] does
     * not exist, it will be created. If a [DbCatalogBrandProductTagRelation] exists on a product but is not included in
     * [tagNames], it will be deleted.
     *
     * Names that differ only by case are collapsed to match the unique index on `lower(name)`. The per-product cap
     * is applied to that collapsed list. Existing tags are reused by persisted spelling, which may differ in case
     * from the request.
     */
    fun setBrandProductTags(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        tagNames: List<String>,
    ) {
        BrandProductTagNameValidator.requireValidNames(tagNames)
        val distinctTagNames = tagNames.distinctBy { it.lowercase() }
        BrandProductTagCountValidator.requireWithinLimit(
            tagNames = distinctTagNames,
            maxTagsPerProduct = settings.get(MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT),
        )

        transactor.callPrimary { session ->
            val existingProduct = productFetcher.findMutableByToken(
                session = session,
                token = productToken,
            )
            if (existingProduct.brandToken != brandToken) {
                throw notFound(productToken)
            }

            val existingBrandProductTags = findAssociatedBrandProductTags(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
            )
            val existingTagsByLowerName = existingBrandProductTags.associateBy { it.name.lowercase() }
            val requestedLowerNames = distinctTagNames.mapToSet { it.lowercase() }

            val tagNamesToCreate = distinctTagNames.filterNot { existingTagsByLowerName.containsKey(it.lowercase()) }
            val tagsToDelete = existingBrandProductTags.filterNot { requestedLowerNames.contains(it.name.lowercase()) }

            for (tagName in tagNamesToCreate) {
                createBrandProductTagInSession(
                    session = session,
                    brandToken = brandToken,
                    productToken = existingProduct.token,
                    tagName = tagName,
                )
            }

            for (tag in tagsToDelete) {
                deleteBrandProductTagInSession(
                    session = session,
                    productToken = existingProduct.token,
                    brandProductTagToken = tag.token,
                )
            }
        }
    }

    private fun createBrandProductTagInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        tagName: String,
    ): BrandProductTag {
        val existingProduct = productFetcher.findMutableByToken(
            session = session,
            token = productToken,
        )

        val dbBrandProductTag = findOrCreateBrandProductTagInSession(
            session = session,
            brandToken = brandToken,
            tagName = tagName,
        )

        val dbBrandProductTagRelation = findBrandProductTagRelation(
            session = session,
            productToken = existingProduct.token,
            brandProductTagToken = dbBrandProductTag.token,
            includeDeleted = true,
        ) ?: dbBrandProductTagRelationFactor.create(
            session = session,
            productToken = existingProduct.token,
            dbBrandProductTag = dbBrandProductTag,
        )

        if (dbBrandProductTagRelation.deleted) {
            dbBrandProductTagRelation.undelete()
            session.update(dbBrandProductTagRelation)
        }

        return wireAdapter.toWire(dbBrandProductTag)
    }

    private fun deleteBrandProductTagInSession(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
    ) {
        val dbBrandProductTagRelation = findBrandProductTagRelation(
            session = session,
            productToken = productToken,
            brandProductTagToken = brandProductTagToken,
        ) ?: throw notFound(message = "brand product tag relation not found")
        dbBrandProductTagRelation.delete()
        session.update(dbBrandProductTagRelation)
        val isThereAnyOtherProductAssociatedWithTheTag = existBrandProductTagRelationsByTag(
            session = session,
            brandProductTagToken = brandProductTagToken,
        )
        if (!isThereAnyOtherProductAssociatedWithTheTag) {
            val dbBrandProductTag = getBrandProductTagByToken(
                session = session,
                token = brandProductTagToken,
            )
            dbBrandProductTag.delete()
            session.update(dbBrandProductTag)
        }
    }

    private fun findOrCreateBrandProductTagInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        tagName: String,
    ): DbCatalogBrandProductTag {
        val dbBrandProductTag = findBrandProductTagByName(
            session = session,
            brandToken = brandToken,
            tagName = tagName,
            includeDeleted = true,
        ) ?: dbBrandProductTagFactory.create(
            session = session,
            name = tagName,
            brandToken = brandToken,
        )

        if (dbBrandProductTag.deleted) {
            dbBrandProductTag.undelete()
            session.update(dbBrandProductTag)
        }

        return dbBrandProductTag
    }

    private fun getBrandProductTagByToken(
        session: ReadSession,
        token: Token<BRAND_PRODUCT_TAG>,
    ): DbCatalogBrandProductTag {
        return CatalogsBrandProductTagQueries.findByToken(
            session = session,
            token = token,
        )
    }

    private fun findBrandProductTagByName(
        session: ReadSession,
        brandToken: Token<BRAND>,
        tagName: String,
        includeDeleted: Boolean = false,
    ): DbCatalogBrandProductTag? {
        return CatalogsBrandProductTagQueries.findBrandProductTagByName(
            session = session,
            brandToken = brandToken,
            tagName = tagName,
            includeDeleted = includeDeleted,
        )
    }

    private fun findBrandProductTagRelation(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
        includeDeleted: Boolean = false,
    ): DbCatalogBrandProductTagRelation? {
        return CatalogsBrandProductTagRelationQueries.findBrandProductTagRelation(
            session = session,
            productToken = productToken,
            brandProductTagToken = brandProductTagToken,
            includeDeleted = includeDeleted,
        )
    }

    private fun existBrandProductTagRelationsByTag(
        session: ReadSession,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
        includeDeleted: Boolean = false,
    ): Boolean {
        return CatalogsBrandProductTagRelationQueries.existBrandProductTagRelationsByTag(
            session = session,
            brandProductTagToken = brandProductTagToken,
            includeDeleted = includeDeleted,
        )
    }

    private fun findBrandProductTagsPaginated(
        session: ReadSession,
        brandToken: Token<BRAND>,
        page: Int,
        pageSize: Int,
        query: String?,
        excludeProduct: Token<PRODUCT>?,
    ): QueryResultWithTotalCount<DbCatalogBrandProductTag> {
        return CatalogsBrandProductTagQueries.findBrandProductTagsPaginated(
            session = session,
            brandToken = brandToken,
            query = query,
            page = page,
            pageSize = pageSize,
            excludeProduct = excludeProduct,
        )
    }

    private fun findAssociatedBrandProductTags(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): List<DbCatalogBrandProductTag> {
        return CatalogsBrandProductTagQueries.findAssociatedBrandProductTags(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
        )
    }

    private fun findAssociatedBrandProductTagsForProducts(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
    ): List<Pair<List<DbCatalogBrandProductTag>, Token<PRODUCT>>> {
        return CatalogsBrandProductTagQueries.findAssociatedBrandProductTagsForProducts(
            session = session,
            productTokens = productTokens,
        ).map { (productToken, brandProducts) ->
            brandProducts to productToken
        }
    }
}
