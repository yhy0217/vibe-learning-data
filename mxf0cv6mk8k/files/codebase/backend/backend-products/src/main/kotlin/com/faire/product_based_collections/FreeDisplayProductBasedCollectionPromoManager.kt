package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.brand.promos.BrandPromoCollectionService
import com.faire.brand.promos.BrandPromoCollectionWriter
import com.faire.brand.promos.DbBrandPromoCollection
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.nullIfEmpty
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.product_based_collections.DbDisplayProduct.Companion.DISPLAY_MATERIAL_CHARACTER_LENGTH
import com.faire.product_based_collections.ProductBasedCollectionPromoManager.ValidatedDisplayProductMetadata
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.ALL_RETAILERS
import com.faire.proto.data.DisplayProductMetadata
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_AMOUNT
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_QUANTITY
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.QUALIFICATION_TYPE_UNKNOWN
import com.faire.proto.data.ProductBasedCollectionPromo.Type.FREE_DISPLAY
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CORE_COLLECTIONS)

@Singleton
internal class FreeDisplayProductBasedCollectionPromoManager @Inject constructor(
    private val displayProductFactory: DbDisplayProduct.Factory,
    private val pbcPromoFactory: DbProductBasedCollectionPromo.Factory,
    private val brandPromoCollectionWriter: BrandPromoCollectionWriter,
    private val clock: Clock,
    private val productBasedCollectionBrandsCache: ProductBasedCollectionBrandsCache,
    private val settings: Settings,
) : ProductBasedCollectionPromoManager {
    override val type = FREE_DISPLAY

    private val DISCOUNT_BPS: Long = 100_00L

    override fun createProductBasedCollectionPromo(
        session: WriteSession,
        brandToken: Token<BRAND>,
        displayProductToken: Token<PRODUCT>,
        dbProductBasedCollection: DbProductBasedCollection,
        promo: ProductBasedCollectionPromo,
        validatedDisplayProductMetadata: ValidatedDisplayProductMetadata,
    ) {
        require(promo.type == type) { "Promo type must be $type." }

        val brandCurrencyUnit = productBasedCollectionBrandsCache.getBrand(brandToken).shopCurrency
        val minOrderCurrencyUnit = promo.minimumOrderAmount!!.currencyUnit()
        requireRequest(brandCurrencyUnit == minOrderCurrencyUnit) {
            "minOrderCurrencyUnit $minOrderCurrencyUnit does not match Brand's Shop Currency Unit $brandCurrencyUnit."
        }

        val localeKey = dbProductBasedCollection.getOriginalLocaleKey() ?: LocaleKey.ENGLISH

        val dbDisplayProduct = displayProductFactory.createDisplayProduct(
            session = session,
            type = validatedDisplayProductMetadata.type,
            material = validatedDisplayProductMetadata.material,
            freeDisplayProductToken = displayProductToken,
            localeKey = localeKey,
        )

        val createdPromo = when (promo.qualificationType) {
            MINIMUM_AMOUNT -> pbcPromoFactory.createOrderAmountPromoForFreeDisplay(
                session = session,
                forCollection = dbProductBasedCollection,
                freeDisplayProduct = dbDisplayProduct,
                qualificationAmount = promo.minimumOrderAmount!!,
                isActive = getPossibleActiveStateForPromo(session, brandToken, promo.isActive!!),
            )
            QUALIFICATION_TYPE_UNKNOWN,
            MINIMUM_QUANTITY,
            null,
            -> throw badRequest("Unsupported ${promo.qualificationType}")
        }

        dbProductBasedCollection.promos += createdPromo
    }

    override fun updateProductBasedCollectionPromo(
        session: WriteSession,
        newStatePromo: ProductBasedCollectionPromo,
        dbPromo: DbProductBasedCollectionPromo,
        brandToken: Token<BRAND>,
    ) {
        val promoCurrencyUnit = dbPromo.minOrderAmount!!.currencyUnit()

        val minOrderCurrencyUnit = newStatePromo.minimumOrderAmount!!.currencyUnit()
        requireRequest(promoCurrencyUnit == minOrderCurrencyUnit) {
            "minOrderCurrencyUnit $minOrderCurrencyUnit does not match existing promo Currency Unit $promoCurrencyUnit."
        }
        // TODO(RS) can only update if collection is not published
        dbPromo.setMinOrderAmount(newStatePromo.minimumOrderAmount)

        dbPromo.setActiveState(
            getPossibleActiveStateForPromo(session, brandToken, newStatePromo.isActive!!, dbPromo.isActive),
        )

        dbPromo.freeDisplayProduct.setDisplayType(newStatePromo.displayProductMetadata!!.type!!)

        dbPromo.freeDisplayProduct.setDisplayMaterial(
            session = session,
            newMaterial = newStatePromo.displayProductMetadata!!.material,
            localeKey = dbPromo.productBasedCollection.getOriginalLocaleKey() ?: LocaleKey.ENGLISH,
        )
    }

    override fun createBrandPromoCollection(
        session: WriteSession,
        promoCode: String,
        brandToken: Token<BRAND>,
        dbPromo: DbProductBasedCollectionPromo,
    ): DbBrandPromoCollection {
        val productToken = dbPromo.freeDisplayProduct.productToken

        val freeDisplayBrandPromo = BrandPromo(
            discountBps = DISCOUNT_BPS,
            productToken = productToken.id,
            geoConstraintsAvailableIn = BrandPromoCollectionService.supportedPromotionGeoConstraints(settings),
            program = BRAND_PROMOTION,
        )

        brandPromoCollectionWriter.validateCreatePromoCollectionRequest(
            brandToken = brandToken,
            type = BrandPromoCollection.Type.PRODUCT,
            program = BRAND_PROMOTION,
            startAt = clock.currentDateTime(),
            endAt = null,
            productShipAvailability = ALL_PRODUCTS,
            retailerAudience = ALL_RETAILERS,
            promos = listOf(freeDisplayBrandPromo),
            isBrandFunded = true,
            promotionalEventType = null,
        )

        return brandPromoCollectionWriter.createInSession(
            session = session,
            brandToken = brandToken,
            type = BrandPromoCollection.Type.PRODUCT,
            program = BRAND_PROMOTION,
            code = promoCode,
            startAt = clock.currentDateTime(),
            endAt = null,
            productShipAvailability = ALL_PRODUCTS,
            retailerAudience = ALL_RETAILERS,
            promos = listOf(freeDisplayBrandPromo),
            isBrandFunded = true,
            promotionalEventType = null,
            dbProductBasedCollection = null,
        )
    }

    private fun getPossibleActiveStateForPromo(
        session: ReadSession,
        brandToken: Token<BRAND>,
        newActiveState: Boolean,
        existingActiveState: Boolean = false,
    ): Boolean {
        // No-op
        if (newActiveState == existingActiveState) return newActiveState

        // Not trying to activate promo
        if (!newActiveState) return false

        if (
            settings.get(
                brandToken,
                ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902,
            )
        ) {
            return true
        }

        // trying to activate a promo
        val brandHasActivePromo = ProductBasedCollectionPromoQueries.brandHasActivePbcDisplayPromo(session, brandToken)
        if (brandHasActivePromo) {
            logger.warn("brand: $brandToken already has an active promo. Creating an inactive promo.")
        }

        return !brandHasActivePromo
    }

    override fun getValidatedDisplayProductMetadata(
        brandToken: Token<BRAND>,
        displayProductMetadata: DisplayProductMetadata,
    ): ValidatedDisplayProductMetadata {
        val displayType = requireNotNull(displayProductMetadata.type) { "Display type is required." }
        val displayName = requireNotNull(displayProductMetadata.name) { "Display name is required." }
        val displayDescription = requireNotNull(displayProductMetadata.description) { "Display description is required." }
        val displayImage = requireNotNull(displayProductMetadata.image) { "Display image is required." }
        val displayMeasurements =
            requireNotNull(displayProductMetadata.measurements) { "Display measurements are required." }
        val displayValue = requireNotNull(displayProductMetadata.displayValue) { "Display value is required." }
        val displayMaterial = displayProductMetadata.material?.nullIfEmpty()
        if (displayMaterial != null) {
            require(displayMaterial.length <= DISPLAY_MATERIAL_CHARACTER_LENGTH) {
                "Material length must be less than or equal to 100 characters."
            }
        }

        val brandCurrencyUnit = productBasedCollectionBrandsCache.getBrand(brandToken).shopCurrency
        val displayCurrencyUnit = displayProductMetadata.displayValue!!.currencyUnit()
        requireRequest(brandCurrencyUnit == displayCurrencyUnit) {
            "Display Currency Unit $displayCurrencyUnit does not match Brand's Shop Currency Unit $brandCurrencyUnit"
        }

        return ValidatedDisplayProductMetadata(
            type = displayType,
            name = displayName,
            description = displayDescription,
            image = displayImage,
            measurements = displayMeasurements,
            value = displayValue,
            material = displayMaterial,
            sku = displayProductMetadata.productSku,
        )
    }
}
