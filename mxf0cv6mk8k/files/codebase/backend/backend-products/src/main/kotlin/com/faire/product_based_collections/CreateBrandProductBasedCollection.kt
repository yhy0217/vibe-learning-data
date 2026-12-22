package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.session.SessionDataProvider
import com.faire.images.ImageOwnershipChecker
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType.LINE_SHEET
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CreateBrandProductBasedCollection @Inject constructor(
    private val transactor: Transactor,
    private val sessionDataProvider: SessionDataProvider,
    private val productBasedCollectionValidator: ProductBasedCollectionValidator,
    private val productBasedCollectionLock: ProductBasedCollectionLock,
    private val imageOwnershipChecker: ImageOwnershipChecker,
    private val collectionPersistence: BrandProductBasedCollectionPersistence,
    private val collectionVideos: BrandProductBasedCollectionVideos,
    private val collectionResponseRenderer: BrandProductBasedCollectionResponseRenderer,
    private val productBasedCollectionPromoManagerProvider: ProductBasedCollectionPromoManagerProvider,
    private val displayProductManager: DisplayProductManager,
    private val validatedDisplayProductMetadataDisplayConverter: ValidatedDisplayProductMetadataDisplayConverter,
    private val productBasedCollectionPromoService: InternalProductBasedCollectionPromoService,
    private val jobPublisher: JobPublisher,
) {
    fun createProductBasedCollection(productBasedCollection: ProductBasedCollection): ProductBasedCollection {
        val brandToken = productBasedCollection.brandToken?.toToken<BRAND>() ?: throw badRequest("brandToken is required")

        if (productBasedCollection.token != null) {
            throw badRequest("Cannot set `token` when creating new collection")
        }

        if (productBasedCollection.type == LINE_SHEET) {
            throw forbidden("Line Sheets are not supported.")
        }

        val sessionData = sessionDataProvider.getOrThrow()
        val isEmployeeOrOwner = sessionData.isEmployee || sessionData.isUserOf(brandToken)
        if (!isEmployeeOrOwner) {
            throw forbidden()
        }

        productBasedCollectionValidator.validateCreate(productBasedCollection)

        val collection = productBasedCollectionLock.withLock(brandToken) {
            validateImageOwnership(productBasedCollection.image?.token, brandToken)
            validateImageOwnership(productBasedCollection.bannerImage?.token, brandToken)

            // If we need to create promos, we need to create a display product in between creating the product-based
            // collection and the promotions. To do this, we create the product-based collection in `DRAFT` to let any
            // failure cases gracefully leave the data state in a 'reasonable' state (e.g. a `DRAFT` collection rather than
            // invalid `PUBLISHED`.
            val initialCollection = productBasedCollection.copy(
                state = if (productBasedCollection.hasPromos()) {
                    ProductBasedCollectionState.DRAFT
                } else {
                    productBasedCollection.state
                },
            )

            val collectionToken = transactor.callPrimary { session ->
                val dbProductBasedCollection = collectionPersistence.saveNewProductBasedCollection(
                    session = session,
                    brandToken = brandToken,
                    productBasedCollection = initialCollection,
                )

                collectionVideos.replaceProductBasedCollectionVideos(
                    session = session,
                    dbProductBasedCollection = dbProductBasedCollection,
                    newProductBasedCollectionVideosList = productBasedCollection.productBasedCollectionVideos,
                )

                dbProductBasedCollection.token
            }

            createPromosForNewCollection(
                productBasedCollection = productBasedCollection,
                brandToken = brandToken,
                collectionToken = collectionToken,
            )

            collectionResponseRenderer.fetchEnrichedCollectionFromDatabase(collectionToken)
        }

        jobPublisher.publish(RetailerBrandInsightNewProductBasedCollectionJob(collection.token!!.toToken()))
        return collection
    }

    private fun createPromosForNewCollection(
        productBasedCollection: ProductBasedCollection,
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
    ) {
        requireRequest(productBasedCollection.productBasedCollectionPromos.size <= 1) {
            "For a new collection, productBasedCollectionPromos field cannot have more than 1 item, but can be empty."
        }

        if (!productBasedCollection.hasPromos()) return

        val promoToCreate = productBasedCollection.productBasedCollectionPromos.single()
        val manager = productBasedCollectionPromoManagerProvider.getForType(promoToCreate.type)

        // if we have promos to create, we create a product first (requires RPC)
        val validatedDisplayProductMetadata = manager.getValidatedDisplayProductMetadata(
            brandToken = brandToken,
            displayProductMetadata = promoToCreate.displayProductMetadata!!,
        )

        val displayProductToken = displayProductManager.create(
            createData = validatedDisplayProductMetadataDisplayConverter.convert(
                brandToken = brandToken,
                collectionToken = collectionToken,
                displayProductToCreate = validatedDisplayProductMetadata,
            ),
        )

        // Then create the promos + display product
        transactor.callPrimary { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(session, collectionToken)
            dbProductBasedCollection.state = checkNotNull(productBasedCollection.state) { "productBasedCollection.state" }
            session.update(dbProductBasedCollection)

            productBasedCollectionPromoService.createProductBasedCollectionPromos(
                session = session,
                brandToken = brandToken,
                displayProductToken = displayProductToken,
                dbProductBasedCollection = dbProductBasedCollection,
                productBasedCollectionPromos = productBasedCollection.productBasedCollectionPromos,
            )
        }
    }

    private fun validateImageOwnership(
        imageToken: String?,
        brandToken: Token<BRAND>,
    ) {
        if (imageToken == null) return

        if (!imageOwnershipChecker.isImageOwnedByBrand(imageToken.toToken<IMAGE>(), brandToken)) {
            throw forbidden("Image does not belong to this brand")
        }
    }
}

internal fun ProductBasedCollection.hasPromos(): Boolean = productBasedCollectionPromos.isNotEmpty()
