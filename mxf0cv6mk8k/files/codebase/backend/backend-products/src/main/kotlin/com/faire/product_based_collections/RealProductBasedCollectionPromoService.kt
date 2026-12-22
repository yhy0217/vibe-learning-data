package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.brand.promos.BrandPromoEditHistory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.common.filterNotNullToSet
import com.faire.common.filterNotNullValues
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.nullIfBlank
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductQueries
import com.faire.product_based_collections.InternalProductBasedCollectionPromoService.ProductBaseCollectionFromProductInfo
import com.faire.product_based_collections.InternalProductBasedCollectionPromoService.PromoUpdateIdentifier
import com.faire.product_based_collections.InternalProductBasedCollectionPromoService.PromoUpdates
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionState
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CORE_COLLECTIONS)

/**
 * PBC promo lifecycle
 * PBC_OLD    PBC_NEW     PBCPromo.isActive   BrandPromo    ActiveBrandPromo    ArchivedBrandPromo
 *            DRAFT       false               NA            NA                  []
 * DRAFT      PUBLISHED   true                ACTIVE        bp_1                []
 * PUBLISHED  PUBLISHED   false               EXPIRE        NULL                bp_1
 * PUBLISHED  ARCHIVED    false               NA            NULL                bp_1
 * ARCHIVED   PUBLISHED   true                ACTIVE        bp_2                bp_1
 * PUBLISHED  DELETED     false               EXPIRE        NULL                bp_1, bp_2
 */

@Singleton
internal class RealProductBasedCollectionPromoService @Inject constructor(
    private val transactor: Transactor,
    private val productBasedCollectionPromoManagerProvider: ProductBasedCollectionPromoManagerProvider,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
    private val brandPromoEditHistory: BrandPromoEditHistory,
    private val sessionDataProvider: SessionDataProvider,
) : InternalProductBasedCollectionPromoService {

    override fun getCollectionTokenContainingFreeDisplayProduct(
        displayProductToken: Token<PRODUCT>,
    ): ProductBaseCollectionFromProductInfo? {
        val productBasedCollection = transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, displayProductToken)

            if (dbProduct.merchandisingType != DISPLAY) {
                logger.warn("Product $displayProductToken is not a Display product.")
                return@callReplicaReadOnly null
            }

            val dbProductBasedCollection = ProductBasedCollectionQueries.findCollectionContainingFreeDisplayProduct(
                session = session,
                freeDisplayProduct = dbProduct,
            )

            if (dbProductBasedCollection == null) {
                logger.warn("No product based collection found for display product $displayProductToken.")
                return@callReplicaReadOnly null
            }

            val dbBrand = dbProductBasedCollection.brand
            val isPubliclyVisible = dbProductBasedCollection.state == ProductBasedCollectionState.PUBLISHED && dbBrand.active
            if (!isPubliclyVisible && !sessionDataProvider.getOrThrow().isUserOf(dbBrand.token)) {
                return@callReplicaReadOnly null
            }

            dbProductBasedCollection.toWireWithoutItems(wireAdapter)
        } ?: return null

        return ProductBaseCollectionFromProductInfo(
            token = productBasedCollection.token!!.toToken(),
            name = productBasedCollection.name!!,
        )
    }

    override fun createProductBasedCollectionPromos(
        session: WriteSession,
        brandToken: Token<BRAND>,
        displayProductToken: Token<PRODUCT>,
        dbProductBasedCollection: DbProductBasedCollection,
        productBasedCollectionPromos: List<ProductBasedCollectionPromo>,
    ) {
        requireRequest(productBasedCollectionPromos.size <= 1) {
            "For a new collection, productBasedCollectionPromos field cannot have more than 1 item, but can be empty."
        }
        val promoToCreate = productBasedCollectionPromos.singleOrNull() ?: return

        val manager = productBasedCollectionPromoManagerProvider.getForType(promoToCreate.type)

        val validatedData = manager.getValidatedDisplayProductMetadata(brandToken, promoToCreate.displayProductMetadata!!)
        manager.createProductBasedCollectionPromo(
            session = session,
            brandToken = brandToken,
            displayProductToken = displayProductToken,
            dbProductBasedCollection = dbProductBasedCollection,
            promo = promoToCreate,
            validatedDisplayProductMetadata = validatedData,
        )

        onCollectionStateTransition(session, dbProductBasedCollection)
    }

    // TODO let's rename this method to match what it does
    override fun updateProductBasedCollectionPromos(
        session: WriteSession,
        newStatePromos: List<ProductBasedCollectionPromo>,
        dbProductBasedCollection: DbProductBasedCollection,
        displayProductsByIdentifier: Map<PromoUpdateIdentifier, Token<PRODUCT>>,
    ) {
        val wiredCollection = wireAdapter.toWire(dbProductBasedCollection)

        val filteredPromos = validatePromoUpdateAndExtractNewVsUpdated(
            currentProductBasedCollection = wiredCollection,
            newStatePromos = newStatePromos,
        )

        val newPromos = filteredPromos.newPromos
        val existingPromos = filteredPromos.existingPromos

        val newStatePromoMap = existingPromos.associateBy { it.token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>() }

        val brandToken = dbProductBasedCollection.brand.token

        // update existing promos
        for (dbPromo in dbProductBasedCollection.promos) {
            val manager = productBasedCollectionPromoManagerProvider.getForType(dbPromo.type)

            val statePromo = newStatePromoMap.getValue(dbPromo.token)

            manager.updateProductBasedCollectionPromo(
                session = session,
                newStatePromo = statePromo,
                dbPromo = dbPromo,
                brandToken = brandToken,
            )
        }

        // create new promos
        for (statePromo in newPromos) {
            val manager = productBasedCollectionPromoManagerProvider.getForType(statePromo.type)

            val validatedData = manager.getValidatedDisplayProductMetadata(
                brandToken = brandToken,
                displayProductMetadata = statePromo.displayProductMetadata!!,
            )

            val displayProductToken = displayProductsByIdentifier.getValue(PromoUpdateIdentifier.fromPromo(statePromo))

            manager.createProductBasedCollectionPromo(
                session = session,
                brandToken = brandToken,
                displayProductToken = displayProductToken,
                dbProductBasedCollection = dbProductBasedCollection,
                promo = statePromo,
                validatedDisplayProductMetadata = validatedData,
            )
        }

        onCollectionStateTransition(session, dbProductBasedCollection)
    }

    override fun validatePromoUpdateAndExtractNewVsUpdated(
        currentProductBasedCollection: ProductBasedCollection,
        newStatePromos: List<ProductBasedCollectionPromo>,
    ): PromoUpdates {
        val existingTokens = transactor.callPrimaryReadOnly { session ->
            ProductBasedCollectionPromoQueries
                .findPbcPromoTokensByPbcToken(session, currentProductBasedCollection.token!!.toToken())
        }

        val specifiedPromos = currentProductBasedCollection.productBasedCollectionPromos

        if (specifiedPromos.isEmpty() && newStatePromos.isEmpty()) return PromoUpdates(listOf(), listOf())

        val (newPromos, existingPromos) = newStatePromos.partition { it.token == null }
        val requestedTokens = existingPromos.mapToSet { it.token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>() }

        if (!existingTokens.containsAll(requestedTokens)) {
            throw badRequest("Request contains mismatching ProductBasedCollectionPromo")
        }

        if (!requestedTokens.containsAll(existingTokens)) {
            throw badRequest("Request is missing an existing ProductBasedCollectionPromo")
        }

        validatePromoUpdateRequests(newStatePromos)

        return PromoUpdates(newPromos = newPromos, existingPromos = existingPromos)
    }

    override fun deactivateProductBasedCollectionPromos(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
    ) {
        for (dbPromo in dbProductBasedCollection.promos) {
            dbPromo.setActiveState(false)
            deactivateProductBasedCollectionPromo(session, dbPromo)
        }
    }

    override fun getProductBasedCollectionBpcTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Set<Token<BRAND_PROMO_COLLECTION>> = getProductBasedCollectionPromos(session, brandToken)
        .mapNotNullToSet { it.activeBrandPromoCollection?.token }

    override fun getProductBasedCollectionNames(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productBasedCollectionTokensByBrandPromoCollection: Map<Token<BRAND_PROMO_COLLECTION>, Token<PRODUCT_BASED_COLLECTION>?>,
    ): Map<Token<BRAND_PROMO_COLLECTION>, String> {
        if (productBasedCollectionTokensByBrandPromoCollection.isEmpty()) return mapOf()

        val dbCollectionsByToken = ProductBasedCollectionQueries.findByTokensAndBrandToken(
            session = session,
            tokens = productBasedCollectionTokensByBrandPromoCollection.values.filterNotNullToSet(),
            brandToken = brandToken,
        ).associateBy { it.token }
        val dbFreeDisplayCollectionsByBrandPromoCollection =
            if (productBasedCollectionTokensByBrandPromoCollection.containsValue(null)) {
                getProductBasedCollectionPromos(session, brandToken)
                    .flatMap { dbPromo ->
                        (listOfNotNull(dbPromo.activeBrandPromoCollection) + dbPromo.deactivatedBrandPromoCollections)
                            .map { it.token to dbPromo.productBasedCollection }
                    }
                    .toMap()
            } else {
                mapOf()
            }

        return productBasedCollectionTokensByBrandPromoCollection
            .mapValues { (brandPromoCollectionToken, collectionToken) ->
                val dbCollection = if (collectionToken != null) {
                    dbCollectionsByToken[collectionToken]
                } else {
                    dbFreeDisplayCollectionsByBrandPromoCollection[brandPromoCollectionToken]
                }
                val localizedData = dbCollection?.let { wireAdapter.getDataForLocale(it) }
                (localizedData?.nameTranslation?.text ?: dbCollection?.name)?.nullIfBlank()
            }
            .filterNotNullValues()
    }

    private fun getProductBasedCollectionPromos(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbProductBasedCollectionPromo> = ProductBasedCollectionPromoQueries.findPbcPromosByBrandToken(
        session = session,
        brandToken = brandToken,
    )

    private fun onCollectionStateTransition(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
    ) {
        for (dbPromo in dbProductBasedCollection.promos) {
            transitionPromoCollection(
                session = session,
                brandToken = dbProductBasedCollection.brand.token,
                dbPromo = dbPromo,
            )
        }
    }

    private fun transitionPromoCollection(
        session: WriteSession,
        brandToken: Token<BRAND>,
        dbPromo: DbProductBasedCollectionPromo,
    ) {
        when {
            shouldActivatePromo(
                state = dbPromo.productBasedCollection.state,
                isPromoActive = dbPromo.isActive,
            ) ->
                if (dbPromo.activeBrandPromoCollection == null) {
                    activateProductBasedCollectionPromo(
                        session = session,
                        brandToken = brandToken,
                        dbProductBasedCollectionPromo = dbPromo,
                    )
                }
            shouldDeactivatePromo(
                state = dbPromo.productBasedCollection.state,
                isPromoActive = dbPromo.isActive,
            ) -> {
                if (dbPromo.activeBrandPromoCollection != null) {
                    deactivateProductBasedCollectionPromo(
                        session = session,
                        dbProductBasedCollectionPromo = dbPromo,
                    )
                }
            }
        }
    }

    private fun shouldActivatePromo(
        state: ProductBasedCollectionState,
        isPromoActive: Boolean,
    ): Boolean {
        return state == ProductBasedCollectionState.PUBLISHED && isPromoActive
    }

    private fun shouldDeactivatePromo(
        state: ProductBasedCollectionState,
        isPromoActive: Boolean,
    ): Boolean {
        return !(state == ProductBasedCollectionState.PUBLISHED && isPromoActive)
    }

    private fun activateProductBasedCollectionPromo(
        session: WriteSession,
        brandToken: Token<BRAND>,
        dbProductBasedCollectionPromo: DbProductBasedCollectionPromo,
    ) {
        val manager = productBasedCollectionPromoManagerProvider.getForType(dbProductBasedCollectionPromo.type)

        val dbBrandPromoCollection = manager.createBrandPromoCollection(
            session = session,
            promoCode = generatePromotionCode(session, dbProductBasedCollectionPromo),
            brandToken = brandToken,
            dbPromo = dbProductBasedCollectionPromo,
        )

        dbProductBasedCollectionPromo.activeBrandPromoCollection = dbBrandPromoCollection
        session.update(dbProductBasedCollectionPromo)
    }

    private fun deactivateProductBasedCollectionPromo(
        session: WriteSession,
        dbProductBasedCollectionPromo: DbProductBasedCollectionPromo,
    ) {
        val activatedBpcPromo = dbProductBasedCollectionPromo.activeBrandPromoCollection ?: return

        dbProductBasedCollectionPromo.deactivateBrandPromoCollection()

        brandPromoEditHistory.recordingEdits(session, activatedBpcPromo.token) {
            activatedBpcPromo.endAt = clock.currentDateTime()
            activatedBpcPromo.setState(session, BrandPromoCollection.State.CANCELED)
        }

        session.update(dbProductBasedCollectionPromo)
    }

    private fun generatePromotionCode(
        @Suppress("UNUSED_PARAMETER") session: ReadSession,
        dbPromo: DbProductBasedCollectionPromo,
    ): String {
        return "${dbPromo.token}_${dbPromo.deactivatedBrandPromoCollections.size + 1}"
    }

    private fun validatePromoUpdateRequests(
        newStatePromos: List<ProductBasedCollectionPromo>,
    ) {
        // throw when there's more than one active free display promos
        val freeDisplayPromos = newStatePromos.filter { it.type == ProductBasedCollectionPromo.Type.FREE_DISPLAY }
        if (freeDisplayPromos.count { it.isActive == true } > 1) {
            throw badRequest("Request contains more than one active free display")
        }
    }
}
