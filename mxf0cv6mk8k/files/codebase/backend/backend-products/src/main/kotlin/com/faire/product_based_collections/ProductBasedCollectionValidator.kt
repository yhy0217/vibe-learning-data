package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.common.toValidatedToken
import com.faire.api.requireAuth
import com.faire.api.requireRequest
import com.faire.brand.promos.BrandPromoCollectionQueries
import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException.Type
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.nullIfBlank
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.product.DbBackendProduct
import com.faire.product.ProductQueries
import com.faire.product_based_collections.DbDisplayProduct.Companion.DISPLAY_MATERIAL_CHARACTER_LENGTH
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_AMOUNT
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_QUANTITY
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.QUALIFICATION_TYPE_UNKNOWN
import com.faire.proto.data.ProductBasedCollectionPromo.Type.FREE_DISPLAY
import com.faire.proto.data.ProductBasedCollectionState.ARCHIVED
import com.faire.proto.data.ProductBasedCollectionState.DELETED
import com.faire.proto.data.ProductBasedCollectionState.DRAFT
import com.faire.proto.data.ProductBasedCollectionState.PRODUCT_BASED_COLLECTION_STATE_UNKNOWN
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.proto.data.ProductBasedCollectionType.LINE_SHEET
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CORE_COLLECTIONS)

@Singleton
internal class ProductBasedCollectionValidator @Inject constructor(
    private val productBasedCollectionBrandsCache: ProductBasedCollectionBrandsCache,
    private val ensureProductReplicationFromCatalogsService: EnsureProductReplicationFromCatalogsService,
) {
    companion object {
        // Bounded so the collection's serialized event stays under Kinesis' 1 MB per-record limit; do not raise without
        // confirming the event payload still fits.
        internal const val MAX_ITEMS_PER_COLLECTION = 8_000
    }

    enum class ItemsUpdateOutcome {
        PROCEED,
        NO_OP,
        ALREADY_APPLIED,
    }

    fun validateCreate(productBasedCollection: ProductBasedCollection) {
        val brandIsValid by lazy(LazyThreadSafetyMode.NONE) {
            val brandToken = productBasedCollection.brandToken
            brandToken != null && isBrandValid(brandToken)
        }

        if (productBasedCollection.items.size > MAX_ITEMS_PER_COLLECTION) {
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_TOO_MANY_PRODUCTS)
        }

        when (productBasedCollection.state) {
            DRAFT -> {
                when {
                    productBasedCollection.type == LINE_SHEET -> {
                        throw ProductBasedCollectionValidationException(type = Type.LINE_SHEETS_DO_NOT_SUPPORT_DRAFT)
                    }

                    !brandIsValid -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_BRAND)
                    }

                    productBasedCollection.name.isNullOrEmpty() -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_NAME)
                    }
                }
            }

            PUBLISHED -> {
                val type = productBasedCollection.type ?: COLLECTION
                when {
                    !brandIsValid -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_BRAND)
                    }

                    productBasedCollection.name.isNullOrEmpty() -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_NAME)
                    }

                    type == COLLECTION && productBasedCollection.image == null -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_IMAGE)
                    }

                    productBasedCollection.items.isEmpty() -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_EMPTY_PRODUCTS)
                    }
                }

                throwIfBrandNotEligible(productBasedCollection.type)
            }

            PRODUCT_BASED_COLLECTION_STATE_UNKNOWN, ARCHIVED, DELETED, null -> {
                throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_STATE)
            }
        }

        ensureReplication(productBasedCollection)

        validatePromos(productBasedCollection.productBasedCollectionPromos)
    }

    fun validateUpdate(productBasedCollection: ProductBasedCollection) {
        val brandIsValid by lazy(LazyThreadSafetyMode.NONE) {
            val brandToken = productBasedCollection.brandToken
            brandToken != null && isBrandValid(brandToken)
        }

        when (productBasedCollection.state) {
            DRAFT -> {
                when {
                    !brandIsValid -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_BRAND)
                    }

                    productBasedCollection.name.isNullOrEmpty() -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_NAME)
                    }
                }
            }

            PUBLISHED, ARCHIVED -> {
                val type = productBasedCollection.type ?: COLLECTION

                when {
                    !brandIsValid -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_BRAND)
                    }

                    productBasedCollection.name.isNullOrEmpty() -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_NAME)
                    }

                    type == COLLECTION && productBasedCollection.image == null -> {
                        throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_IMAGE)
                    }
                }

                throwIfBrandNotEligible(productBasedCollection.type)
            }

            PRODUCT_BASED_COLLECTION_STATE_UNKNOWN, DELETED, null -> {
                throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_STATE)
            }
        }

        ensureReplication(productBasedCollection)

        validatePromos(productBasedCollection.productBasedCollectionPromos)
    }

    fun validateUpdateInSession(session: ReadSession, productBasedCollection: ProductBasedCollection) {
        if (productBasedCollection.state != PUBLISHED && productBasedCollection.state != ARCHIVED) return

        if (!isArchiveValid(session, productBasedCollection)) {
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_ARCHIVING)
        }
    }

    fun validateItemsUpdate(
        session: ReadSession,
        brandToken: Token<BRAND>,
        dbProductBasedCollection: DbProductBasedCollection,
        updateRequest: UpdateProductBasedCollectionItemRequest,
    ): ItemsUpdateOutcome {
        requireAuth(dbProductBasedCollection.brand.token == brandToken)
        requireRequest(
            BrandPromoCollectionQueries.singleOrNullByProductBasedCollection(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
            ) == null,
        ) { "Cannot modify collection with a live collection promotion" }

        val createdProductIds = resolveCreatedProductIds(session, updateRequest)
        val deletedItemTokens = updateRequest.deletedItems.mapNotNullToSet { item ->
            item.token?.toToken<TokenType.PRODUCT_BASED_COLLECTION_ITEM>()
        }

        if (createdProductIds.isEmpty() && deletedItemTokens.isEmpty()) {
            return ItemsUpdateOutcome.NO_OP
        }

        val items = ProductBasedCollectionQueries.getAllProductBasedCollectionItems(
            session = session,
            productBasedCollectionToken = dbProductBasedCollection.token,
        )
        val remainingProductIds = items
            .filterNot { it.token in deletedItemTokens }
            .mapTo(mutableSetOf()) { it.productId }

        val requestIsApplied = items.none { it.token in deletedItemTokens } &&
            remainingProductIds.containsAll(createdProductIds)
        if (requestIsApplied) {
            return ItemsUpdateOutcome.ALREADY_APPLIED
        }

        val itemCountAfterUpdate =
            items.size - updateRequest.deletedItems.size + updateRequest.createdItems.size
        if (itemCountAfterUpdate > MAX_ITEMS_PER_COLLECTION) {
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_TOO_MANY_PRODUCTS)
        }

        if (dbProductBasedCollection.state == PUBLISHED &&
            updateRequest.createdItems.isEmpty() &&
            items.size == updateRequest.deletedItems.size
        ) {
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_EMPTY_PRODUCTS)
        }

        if (createdProductIds.any { it in remainingProductIds }) {
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_DUPLICATE_PRODUCTS)
        }

        return ItemsUpdateOutcome.PROCEED
    }

    private fun resolveCreatedProductIds(
        session: ReadSession,
        updateRequest: UpdateProductBasedCollectionItemRequest,
    ): Set<Id<DbBackendProduct>> {
        // Rejected here rather than skipped as a no-op, since an unresolvable item would look like nothing was asked for.
        val createdProductTokens = updateRequest.createdItems.map { item ->
            val product = item.product ?: throw badRequest("product inside collection item is mandatory")
            val productToken = product.productToken
                ?: throw badRequest("productToken inside collection item product is mandatory")
            productToken.toToken<TokenType.PRODUCT>()
        }
        if (createdProductTokens.isEmpty()) return setOf()

        val distinctCreatedProductTokens = createdProductTokens.toSet()
        if (distinctCreatedProductTokens.size < createdProductTokens.size) {
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_DUPLICATE_PRODUCTS)
        }

        return ProductQueries.findIdsByTokens(session, distinctCreatedProductTokens).values.toSet()
    }

    private fun isArchiveValid(
        session: ReadSession,
        productBasedCollection: ProductBasedCollection,
    ): Boolean {
        if (productBasedCollection.state == ARCHIVED) {
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(session, productBasedCollection.token!!)
            if (dbProductBasedCollection.state !in setOf(PUBLISHED, ARCHIVED)) {
                return false
            }
        }
        return true
    }

    private fun isBrandValid(
        brandToken: String,
    ): Boolean {
        val token = brandToken.toValidatedToken<BRAND>()
        val cachedBrands = productBasedCollectionBrandsCache.getBrandsByTokens(setOf(token))
        return cachedBrands.containsKey(token)
    }

    // This validation is the same for both create and update.
    // These should all be prevented by the UI, which is why the error is the same for all of them
    private fun validatePromos(promos: List<ProductBasedCollectionPromo>) {
        if (promos.isEmpty()) return

        fun throwPromoExceptionWithLogMessage(message: String) {
            logger.warn(message)
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_PROMO_VALIDATION)
        }

        if (promos.size > 1) throwPromoExceptionWithLogMessage("Only one promo is allowed per collection")
        val promo = promos.single()

        when (promo.qualificationType) {
            MINIMUM_AMOUNT -> {
                if (promo.minimumOrderAmount == null) {
                    throwPromoExceptionWithLogMessage("Missing minimumOrderAmount")
                }
            }

            MINIMUM_QUANTITY -> throwPromoExceptionWithLogMessage("MINIMUM_QUANTITY qualificationType is not implemented.")
            QUALIFICATION_TYPE_UNKNOWN,
            null,
            -> throwPromoExceptionWithLogMessage("Invalid qualification type: ${promo.qualificationType}")
        }

        if (promo.type != FREE_DISPLAY) throwPromoExceptionWithLogMessage("Invalid promo type (${promo.type})")
        if (promo.isActive == null) throwPromoExceptionWithLogMessage("Missing isActive")

        val productMetadata = promo.displayProductMetadata
        if (productMetadata == null) throwPromoExceptionWithLogMessage("Missing displayProductMetadata")

        with(productMetadata!!) {
            if (this.type == null) throwPromoExceptionWithLogMessage("Missing displayProductMetadata.type")
            if (this.name == null) throwPromoExceptionWithLogMessage("Missing displayProductMetadata.name")
            if (this.description.isNullOrBlank()) {
                throwPromoExceptionWithLogMessage("Missing displayProductMetadata.description")
            }
            if (this.displayValue == null) {
                throwPromoExceptionWithLogMessage(
                    "Missing displayProductMetadata.displayValue",
                )
            }
            if (this.measurements == null) throwPromoExceptionWithLogMessage("Missing displayProductMetadata.measurements")
            if (this.image == null) throwPromoExceptionWithLogMessage("Missing displayProductMetadata.measurements")
            val material = this.material?.nullIfBlank()
            if (material != null && material.length > DISPLAY_MATERIAL_CHARACTER_LENGTH) {
                throwPromoExceptionWithLogMessage("Material is too long")
            }
        }
    }

    private fun throwIfBrandNotEligible(
        type: ProductBasedCollectionType?,
    ) {
        if (type == LINE_SHEET) {
            throw forbidden("Line Sheets are deprecated")
        }
    }

    private fun ensureReplication(productBasedCollection: ProductBasedCollection) {
        // First get all of the product and option tokens from the collection items
        val productTokens = productBasedCollection.items.mapNotNullToSet { item ->
            item.product?.productToken?.toToken<TokenType.PRODUCT>()
        }

        val optionTokens = productBasedCollection.items.flatMap { item ->
            item.product?.productOptionTokens?.map { it.toToken<TokenType.PRODUCT_OPTION>() } ?: listOf()
        }.toSet()

        // Ensure that all the products and options are replicated
        ensureProductReplicationFromCatalogsService.checkAndForceProductsReplication(productTokens)
        ensureProductReplicationFromCatalogsService.checkAndForceProductOptionsReplication(optionTokens)
    }
}
