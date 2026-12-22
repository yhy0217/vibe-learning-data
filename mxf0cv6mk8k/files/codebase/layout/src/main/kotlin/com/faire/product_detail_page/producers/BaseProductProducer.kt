package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UserTranslateStringUtils
import com.faire.common.nullIfEmpty
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionData
import com.faire.layout.persistence.AdminDelistedProductQueries
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.persistence.ProductsQueries
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.MismatchReason
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.measurements.Measurements
import com.faire.translations.OnDemandTranslatable
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class BaseProductProducer @Inject constructor(
    private val wireAdapter: WireAdapter,
    private val uncachedWireAdapter: UncachedWireAdapter,
    private val transactor: Transactor,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val localizedProductDataProvider: LocalizedProductDataProvider,
    private val productOptionsWireCacheHealEnqueuer: ProductOptionsWireCacheHealEnqueuer,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>, sessionData: SessionData): BaseProductData {
        val userLocaleKey = localeKeyProvider.get()

        val replicaProduct = transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductsQueries.findByTokenOrNull(session, productToken) ?: throw notFound(productToken)

            if (sessionData.isBrand && dbProduct.brandToken != sessionData.brandToken) throw notFound(productToken)
            if (isProductNotAvailable(session, sessionData, dbProduct)) throw notFound(productToken)

            val cachedProduct = wireAdapter.toWire(dbProduct)
            val nonDeletedOptions = dbProduct.nonDeletedOptions
            val mismatchReason = nonDeletedOptions.findWireCacheMismatch(cachedProduct.options)
            val wireCacheMismatch = mismatchReason?.let { reason ->
                WireCacheMismatch(
                    reason = reason,
                    cachedOptionsCount = cachedProduct.options.size,
                    dbOptionsCount = nonDeletedOptions.size,
                )
            }
            val rawProduct = if (mismatchReason != null) uncachedWireAdapter.toWire(dbProduct) else cachedProduct

            // The product wire cache is shared across locales, so it holds the English taxonomy type. Re-wire the
            // taxonomy type here, where the wire adapter resolves the request's locale.
            val product = rawProduct.copy(
                taxonomyType = dbProduct.taxonomyType?.let { wireAdapter.toWire(it) },
            )

            ReplicaProduct(
                product = product,
                untranslatedName = dbProduct.name,
                untranslatedDescription = dbProduct.description,
                productMadeIn = dbProduct.madeInCountry ?: BrandQueries.getMadeIn(session, dbProduct.brandToken),
                productOrderabilityCounts = dbProduct.productOrderabilityCounts?.let { counts ->
                    ProductOrderabilityCounts(
                        preorderableOptionsCount = counts.preorderableOptionsCount,
                        immediatelyOrderableOptionsCount = counts.immediatelyOrderableOptionsCount,
                    )
                },
                nonDeletedOptionMeasurements = nonDeletedOptions.map { it.measurements },
                variationStringIds = dbProduct.variationMap?.let { variationMap ->
                    LayoutProductVariationTranslator.collectStringIds(session, productToken, variationMap)
                },
                customizationStringIds = if (product.customizations.isEmpty()) {
                    LayoutProductCustomizationTranslator.CustomizationStringIds.NONE
                } else {
                    LayoutProductCustomizationTranslator.collectStringIds(
                        session = session,
                        productToken = productToken,
                        customizations = dbProduct.customizations,
                    )
                },
                wireCacheMismatch = wireCacheMismatch,
            )
        }

        val wireCacheMismatch = replicaProduct.wireCacheMismatch
        if (wireCacheMismatch != null) {
            productOptionsWireCacheHealEnqueuer.enqueueIfNeeded(
                productToken = productToken,
                reason = wireCacheMismatch.reason,
                cachedOptionsCount = wireCacheMismatch.cachedOptionsCount,
                dbOptionsCount = wireCacheMismatch.dbOptionsCount,
            )
        }

        val translations = localizedProductDataProvider.fetchProductStringTranslations(
            productToken = productToken,
            stringIds = replicaProduct.variationStringIds?.all.orEmpty() +
                replicaProduct.customizationStringIds.all,
            localeKey = userLocaleKey,
        )
        val variationTranslatedProduct = replicaProduct.variationStringIds?.let { variationStringIds ->
            LayoutProductVariationTranslator.translate(
                product = replicaProduct.product,
                stringIds = variationStringIds,
                translations = translations,
            )
        } ?: replicaProduct.product
        val product = LayoutProductCustomizationTranslator.translate(
            product = variationTranslatedProduct,
            stringIds = replicaProduct.customizationStringIds,
            translations = translations,
        )

        val localizedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = userLocaleKey,
            fallbackToEnglish = false,
        )[productToken]
        val originalLocaleKeys = localizedProductDataProvider
            .fetchOriginalLocaleKeys(listOf(productToken))[productToken]
        val nameOriginalLocaleKey = originalLocaleKeys?.name ?: originalLocaleKeys?.description
        val descriptionOriginalLocaleKey = originalLocaleKeys?.description ?: nameOriginalLocaleKey

        val userTranslatedProductName = UserTranslateStringUtils.createForLocale(
            translatedString = localizedData?.name?.nullIfEmpty() ?: replicaProduct.untranslatedName,
            translatedLocaleId = userLocaleKey.toLocaleId(),
            originalString = replicaProduct.untranslatedName,
            originalLocaleId = nameOriginalLocaleKey?.toLocaleId(),
        )

        val storedDescriptionText = localizedData?.description?.nullIfEmpty()
        val description: OnDemandTranslatable? = when {
            storedDescriptionText != null -> OnDemandTranslatable.Translated(
                translation = UserTranslateStringUtils.createForLocale(
                    translatedString = storedDescriptionText,
                    translatedLocaleId = userLocaleKey.toLocaleId(),
                    originalString = replicaProduct.untranslatedDescription,
                    originalLocaleId = descriptionOriginalLocaleKey?.toLocaleId(),
                ),
                field = LocalizableField.PRODUCTS__DESCRIPTION,
            )
            else -> replicaProduct.untranslatedDescription?.nullIfEmpty()?.let { source ->
                OnDemandTranslatable.Untranslated(
                    source = source,
                    sourceLocaleKey = descriptionOriginalLocaleKey,
                    entityToken = productToken,
                    field = LocalizableField.PRODUCTS__DESCRIPTION,
                )
            }
        }

        return BaseProductData(
            product = product,
            userTranslatedProductName = userTranslatedProductName,
            productMadeIn = replicaProduct.productMadeIn,
            description = description,
            productOrderabilityCounts = replicaProduct.productOrderabilityCounts,
            nonDeletedOptionMeasurements = replicaProduct.nonDeletedOptionMeasurements,
        )
    }

    private fun isProductNotAvailable(session: ReadSession, sessionData: SessionData, dbProduct: DbProduct): Boolean {
        return dbProduct.lifecycleState == Product.LifecycleState.SOFT_DELETED ||
            isProductDelisted(session, sessionData, dbProduct.token)
    }

    private fun isProductDelisted(
        session: ReadSession,
        sessionData: SessionData,
        productToken: Token<PRODUCT>,
    ): Boolean {
        val canBeDelistedForUser = sessionData.isBrand ||
            sessionData.isRetailer ||
            sessionData.isLoggedOut

        if (!canBeDelistedForUser) {
            return false
        }

        return AdminDelistedProductQueries.isProductDelisted(session, productToken)
    }

    private data class WireCacheMismatch(
        val reason: MismatchReason,
        val cachedOptionsCount: Int,
        val dbOptionsCount: Int,
    )

    private data class ReplicaProduct(
        val product: LayoutProduct,
        val untranslatedName: String,
        val untranslatedDescription: String?,
        val productMadeIn: Country?,
        val productOrderabilityCounts: ProductOrderabilityCounts?,
        val nonDeletedOptionMeasurements: List<Measurements>,
        val variationStringIds: LayoutProductVariationTranslator.VariationStringIds?,
        val customizationStringIds: LayoutProductCustomizationTranslator.CustomizationStringIds,
        val wireCacheMismatch: WireCacheMismatch?,
    )

    /**
     * Base product data from the replicated Layout product. Use this if you only need wired information to
     * compute a result.
     *
     * [description] is null when the product has no description.
     *
     * [productOrderabilityCounts] lives in the separate `product_orderability_counts` replica and has no
     * [LayoutProduct] counterpart, so it is read here through [DbProduct]'s existing lazy association rather
     * than in a second transaction. Consumers that convert to the monolith `Product` MUST pass it along:
     * `Product.isProductOrderabilityMixed()` compares `null != 0L` on an absent value and therefore reports
     * *every* product as having mixed orderability. Null means the product genuinely has no counts row, which
     * is also what the monolith would see.
     */
    data class BaseProductData(
        val product: LayoutProduct,
        val userTranslatedProductName: UserTranslatedString,
        val productMadeIn: Country?,
        val description: OnDemandTranslatable? = null,
        val productOrderabilityCounts: ProductOrderabilityCounts? = null,
        /**
         * Measurements of every non-soft-deleted option, matching [DbProduct.nonDeletedOptions] (the same option
         * set wired into [product]'s `options`).
         *
         * Carried here rather than read by a downstream producer so it comes from the same replica snapshot as
         * [product]: a separate transaction could observe a different option set and make a consumer filter on
         * measurements that disagree with the rest of the payload. The options collection is loaded once in this
         * transaction to validate the wire-cached options and collect their measurements.
         *
         * Needed because the monolith's `Product.options` is `getNonDeletedOptions()`, so anything ported from
         * there which gates on "does any option have a measurement" has to see the same options or it silently
         * disagrees.
         */
        val nonDeletedOptionMeasurements: List<Measurements> = listOf(),
    )
}
