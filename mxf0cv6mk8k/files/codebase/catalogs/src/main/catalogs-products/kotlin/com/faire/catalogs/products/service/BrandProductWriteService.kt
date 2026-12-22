@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.DataUpdateStrategy
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.jobs.IncrementManualProductCreationMilestoneJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheUpdater
import com.faire.core.cache.WireResult
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.localization.Localizer
import com.faire.persistence.Transactor
import com.faire.product.CustomMerchandisingTypeProductBuilder
import com.faire.product.DefaultBrandPriceService
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductInformationEnhancer
import com.faire.product.ProductLifecycleStateSanitizer
import com.faire.product.ProductOwnershipChecker
import com.faire.product.unsetBackorderUntilDateIfPreorder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.LocalizationDataSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class BrandProductWriteService @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
    private val customMerchandisingTypeProductBuilder: CustomMerchandisingTypeProductBuilder,
    private val productWriteService: ProductWriteService,
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val wireAdapter: WireAdapter,
    private val wireCacheUpdater: WireCacheUpdater,
    private val productInformationEnhancer: ProductInformationEnhancer,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val defaultBrandPriceService: DefaultBrandPriceService,
    private val jobPublisher: JobPublisher,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val productLocalizer: Localizer<Product>,
    private val settings: Settings,
) {
    fun deleteProduct(productToken: Token<PRODUCT>) {
        val sessionData = sessionDataProvider.getOrThrow()
        productOwnershipChecker.checkProductOwner(sessionData, productToken)

        val source = productCreationSourceTracker.getSourceForCurrentUserWith(BRAND_PORTAL_SINGLE_PRODUCT)
        productWriteService.deleteProduct(productToken, source)
    }

    /**
     * [BrandProductUpdate]-adapted implementation. Supports the migration of client APIs towards using the
     * Brand-specific proto for create/update operations.
     */
    fun createProduct(product: BrandProductUpdate): Product {
        if (product.brandToken == null) {
            throw badRequest("Missing brand token")
        }
        val sessionData = sessionDataProvider.getOrThrow()
        sessionData.checkEmployeeOrUserOf(product.brandToken!!)

        val sanitizedProduct = ProductLifecycleStateSanitizer.sanitizeInputProductState(product)

        val productCreationSource =
            productCreationSourceTracker.getSourceForCurrentUserWith(BRAND_PORTAL_SINGLE_PRODUCT)

        val brandToken = product.brandToken!!.toToken<BRAND>()
        val userToken = sessionData.userToken

        if (sanitizedProduct.merchandisingType == CUSTOM) {
            val customBrandProductUpdate = customMerchandisingTypeProductBuilder.build(sanitizedProduct)
            val createResult =
                productWriteService.createProductWithResult(customBrandProductUpdate, productCreationSource)
            maybeIncrementManualProductCreationMilestone(brandToken, userToken, createResult.wasCreated)
            return localize(createResult.product, createResult.wireResult)
        }

        val sanitizedBrandProductUpdate = defaultBrandPriceService.maybeAddDefaultBrandCurrencyPrice(sanitizedProduct)
        val createResult =
            productWriteService.createProductWithResult(sanitizedBrandProductUpdate, productCreationSource)
        maybeIncrementManualProductCreationMilestone(brandToken, userToken, createResult.wasCreated)

        cachePostWriteProduct(createResult.product, createResult.wireResult)
        return enhanceProductResponseWithTranslationOverrides(localize(createResult.product, createResult.wireResult))
    }

    /**
     * [BrandProductUpdate]-adapted implementation. Supports the migration of client APIs towards using the
     * Brand-specific proto for create/update operations.
     */
    fun updateProduct(product: BrandProductUpdate): Product {
        if (product.brandToken == null) {
            throw badRequest("Missing brand token")
        }
        val sessionData = sessionDataProvider.getOrThrow()
        productOwnershipChecker.checkProductOwner(sessionData, product.token!!.toToken())

        val sanitizedProduct = ProductLifecycleStateSanitizer.sanitizeInputProductState(product)
        val sanitizedBrandProductUpdate = defaultBrandPriceService
            .maybeAddDefaultBrandCurrencyPrice(sanitizedProduct)
            .unsetBackorderUntilDateIfPreorder()

        val productCreationSource =
            productCreationSourceTracker.getSourceForCurrentUserWith(BRAND_PORTAL_SINGLE_PRODUCT)
        val updateResult = productWriteService.updateProductWithResult(
            product = sanitizedBrandProductUpdate,
            source = productCreationSource,
            pricesStrategy = DataUpdateStrategy.REPLACE,
            taxonomyTypeSourceStatus = SPECIFIED_BY_BRAND,
        )

        cachePostWriteProduct(updateResult.product, updateResult.wireResult)
        return enhanceProductResponseWithTranslationOverrides(localize(updateResult.product, updateResult.wireResult))
    }

    /**
     * Localizes [product] a second time, after the write commits. The first pass ran inside the write transaction,
     * before the Dynamo translations of the written text were populated, so it can return the previous translation.
     * The second pass reads them from the lookahead cache, so the response carries the text that was just saved.
     */
    private fun localize(product: Product, wireResult: WireResult<Product>): Product {
        if (!settings.get(LocalizationDataSetting.ENABLE_LOOKAHEAD_LOCALIZATION)) return product
        if (wireResult !is WireResult.DynamoLocalized) return product
        val index = wireResult.localizationIndex ?: return product
        return productLocalizer.migratingLocalize(
            dbLocalized = product,
            raw = wireResult.nonLocalized,
            index = index,
        )
    }

    /**
     * Warms the product and option wire caches from the committed ProductManager result instead of performing a
     * second full product materialization. Products wired through the Dynamo adapter are localized on demand, so
     * only their [LocaleKey.RAW] product and option protos are cached.
     */
    private fun cachePostWriteProduct(product: Product, wireResult: WireResult<Product>) {
        val productToken = requireNotNull(product.token) { "Missing product token for post-write cache update" }
        val productVersion = requireNotNull(product.version) { "Missing product version for post-write cache update" }

        if (wireResult is WireResult.DynamoLocalized) {
            cachePostWriteProductForLocale(
                productToken = productToken,
                productVersion = productVersion,
                localeKey = LocaleKey.RAW,
                product = wireResult.nonLocalized,
            )
            wireResult.nonLocalized.options.forEach { option ->
                cachePostWriteProductOption(option, LocaleKey.RAW)
            }
        } else {
            val localeKey = getCurrentLocaleKey()
            cachePostWriteProductForLocale(
                productToken = productToken,
                productVersion = productVersion,
                localeKey = localeKey,
                product = product.copy(translationOverrides = listOf()),
            )
            product.options.forEach { option ->
                cachePostWriteProductOption(option, localeKey)
            }
        }
    }

    private fun cachePostWriteProductForLocale(
        productToken: String,
        productVersion: Long,
        localeKey: LocaleKey,
        product: Product,
    ) {
        wireCacheUpdater.populateCachesFromSource(
            cacheName = DbCatalogProduct.WIRE_CACHE_NAME,
            inMemoryCacheKey = WireCache.InMemoryCacheKey(productToken, localeKey),
            cacheData = WireCache.CacheData(
                version = productVersion,
                message = product,
            ),
        )
    }

    private fun cachePostWriteProductOption(option: ProductOption, localeKey: LocaleKey) {
        val optionToken = requireNotNull(option.token) { "Missing product option token for post-write cache update" }
        val optionVersion = requireNotNull(option.version) { "Missing product option version for post-write cache update" }

        wireCacheUpdater.populateCachesFromSource(
            cacheName = DbCatalogProductOption.WIRE_CACHE_NAME,
            inMemoryCacheKey = WireCache.InMemoryCacheKey(optionToken, localeKey),
            cacheData = WireCache.CacheData(
                version = optionVersion,
                message = option,
            ),
        )
    }

    private fun getCurrentLocaleKey(): LocaleKey {
        return try {
            localeKeyProvider.get()
        } catch (e: Exception) {
            LocaleKey.ENGLISH
        }
    }

    /**
     * Keeps BrandPortal mutation responses aligned with follow-up product reads without reloading and re-wiring
     * the full product.
     */
    private fun enhanceProductResponseWithTranslationOverrides(product: Product): Product {
        return transactor.callPrimaryReadOnly { session ->
            productInformationEnhancer.enhanceProductWithTranslationOverrides(session, product)
        }
    }

    private fun maybeIncrementManualProductCreationMilestone(
        brandToken: Token<BRAND>,
        userToken: Token<USER>?,
        wasCreated: Boolean,
    ) {
        if (!wasCreated || userToken == null) {
            return
        }
        jobPublisher.publish(
            IncrementManualProductCreationMilestoneJob(
                brandToken = brandToken,
                userToken = userToken,
            ),
        )
    }

    fun getProduct(productToken: String): Product {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, productToken.toToken())
            wireAdapter.toWire(dbProduct)
        }
    }
}
