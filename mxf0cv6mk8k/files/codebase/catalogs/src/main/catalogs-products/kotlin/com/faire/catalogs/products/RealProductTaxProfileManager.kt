package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfile
import com.faire.catalogs.persistence.tax.events.ProductTaxProfileEventConsumer
import com.faire.catalogs.persistence.tax.queries.ProductOptionTaxProfileQueries
import com.faire.catalogs.persistence.tax.queries.ProductTaxProfileQueries
import com.faire.catalogs.products.service.CanadaTaxTreatmentValidator
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.common.ProductTaxProfileData
import com.faire.common.ReducedTaxRate
import com.faire.common.ReducedTaxRate.CAN_0_CANADIAN_TAX
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import com.faire.product.ProductTaxProfileReader
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCountryTaxTreatment
import com.faire.proto.data.TaxConfiguration
import com.faire.retailers.internal_service.InternalGetProductTaxProfileRequest
import com.faire.settings.CoreTaxSetting.ENABLE_CANADA_PRODUCT_TAX_TREATMENT_EDITOR_261116
import com.faire.settings.Settings
import com.faire.tax.InternalProductTaxProfilesClient
import com.faire.tax.InternalProductTaxProfilesClient.Companion.toProductTaxProfileEvent
import com.google.common.hash.HashCode
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import com.faire.retailers.internal_service.ReducedTaxRate as ProtoReducedTaxRate

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Responsible for setting the reduced tax rates for product options.
 */
@Singleton
@TagProductArea(ProductArea.TAXES)
internal class RealProductTaxProfileManager @Inject constructor(
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
    private val internalProductTaxProfileClient: InternalProductTaxProfilesClient,
    private val internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    private val productTaxProfileEventConsumer: ProductTaxProfileEventConsumer,
    private val owningBrandCache: OwningBrandCache,
    private val dbProductOptionTaxProfileFactory: DbCatalogProductOptionTaxProfile.Factory,
    private val settings: Settings,
    caffeineProvider: CaffeineProvider,
) : ProductTaxProfileManager, ProductTaxProfileReader {
    // we need to use reduced rates in tax calculations, which can happen on cart
    private val taxProfilesByProductOptionCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(60L),
        cacheName = "ProductOptionTaxProfileDataCache",
        valueTypeLiteral = object : TypeLiteral<ProductTaxProfileData>() {},
        batchLoadFunction = ::loadTaxProfilesForOptions,
        maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.TAXES,
    )

    override fun getTaxConfigurationForProduct(product: Product): TaxConfiguration? {
        // Currently we maintain the profiles to be the same across all options
        val firstProductOptionToken = product.options.firstOrNull()?.token?.toToken<PRODUCT_OPTION>() ?: return null
        return taxProfilesByProductOptionCache.get(firstProductOptionToken).toTaxConfiguration()
    }

    override fun getTaxProfilesForOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductTaxProfileData> {
        return taxProfilesByProductOptionCache.getAll(productOptionTokens)
    }

    override fun getReducedRatesForOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<ReducedTaxRate>> {
        return getTaxProfilesForOptions(productOptionTokens).mapValues { it.value.reducedRates }
    }

    override fun invalidateReducedRatesForOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ) {
        if (productOptionTokens.isNotEmpty()) {
            taxProfilesByProductOptionCache.invalidateAll(productOptionTokens)
        }
    }

    override fun setProductTaxProfile(productToken: Token<PRODUCT>, taxConfiguration: TaxConfiguration) {
        setAndResolveProductTaxProfile(productToken, taxConfiguration, isReapply = false)
    }

    override fun reapplyProductTaxProfile(productToken: Token<PRODUCT>, taxConfiguration: TaxConfiguration) {
        setAndResolveProductTaxProfile(productToken, taxConfiguration, isReapply = true)
    }

    override fun clearProductTaxProfile(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProductOptionTaxProfiles = ProductOptionTaxProfileQueries.findAllByProductToken(session, productToken)
            for (dbProductOptionTaxProfile in dbProductOptionTaxProfiles) {
                dbProductOptionTaxProfile.reduceRatesSha256Hash = null
                session.update(dbProductOptionTaxProfile)
            }
            invalidateReducedRatesForOptions(dbProductOptionTaxProfiles.map { it.productOptionToken })
        }
    }

    override fun setAndGetProductTaxProfile(
        productToken: Token<PRODUCT>,
        taxConfiguration: TaxConfiguration,
    ): TaxConfiguration {
        // Return the configuration we just set to guarantee read-your-writes consistency.
        return setAndResolveProductTaxProfile(productToken, taxConfiguration, isReapply = false).toTaxConfiguration()
            ?: error("Tax profile for product $productToken resolved to no tax configuration: $taxConfiguration")
    }

    private fun setAndResolveProductTaxProfile(
        productToken: Token<PRODUCT>,
        taxConfiguration: TaxConfiguration,
        isReapply: Boolean,
    ): ProductTaxProfileData {
        val taxProfile = validateTaxProfile(productToken, taxConfiguration, isReapply)
        val reducedRatesHash = HashCode.fromString(fetchProductTaxProfileHash(taxProfile)).asBytes()
        transactor.callPrimary { session ->
            val dbProductOptions = ProductQueries.findByToken(session, productToken).getNonDeletedOptions()
            for (dbProductOption in dbProductOptions) {
                val dbExistingProductOptionTaxProfile = ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(
                    session = session,
                    productOptionToken = dbProductOption.token,
                )

                if (dbExistingProductOptionTaxProfile != null) {
                    dbExistingProductOptionTaxProfile.reduceRatesSha256Hash = reducedRatesHash
                    session.update(dbExistingProductOptionTaxProfile)
                } else {
                    dbProductOptionTaxProfileFactory.create(session, dbProductOption, reducedRatesHash)
                }
            }
            invalidateReducedRatesForOptions(dbProductOptions.map { it.token })
        }
        return taxProfile
    }

    private fun validateTaxProfile(
        productToken: Token<PRODUCT>,
        taxConfiguration: TaxConfiguration,
        isReapply: Boolean,
    ): ProductTaxProfileData {
        val taxProfile = resolveTaxProfile(taxConfiguration)
        val brandToken = owningBrandCache.getOwningBrand(productToken)
        validateReducedRatesForBrand(brandToken, taxProfile.reducedRates)
        val countryTaxTreatment = taxProfile.countryTaxTreatment
        if (countryTaxTreatment != null) {
            validateCountryTaxTreatmentForBrand(productToken, brandToken, countryTaxTreatment, isReapply)
        }
        return taxProfile
    }

    private fun resolveTaxProfile(taxConfiguration: TaxConfiguration): ProductTaxProfileData {
        val canada = taxConfiguration.canada
        val reducedRates = getReducedRatesFromTaxConfiguration(taxConfiguration)
        val parsedEveryCountryRate = (taxConfiguration.countryRates.isNotEmpty() || canada != null) &&
            reducedRates.size == taxConfiguration.countryRates.size &&
            reducedRates.distinctBy { it.country }.size == reducedRates.size
        require(parsedEveryCountryRate) {
            "Unable to parse reduced rates from tax configuration: $taxConfiguration"
        }

        if (canada == null) {
            return ProductTaxProfileData(reducedRates = reducedRates, countryTaxTreatment = null)
        }
        CanadaTaxTreatmentValidator.validate(canada)
        if (canada.fullyReduced != null && CAN_0_CANADIAN_TAX in reducedRates) {
            return ProductTaxProfileData(reducedRates = reducedRates, countryTaxTreatment = null)
        }
        return ProductTaxProfileData(
            reducedRates = reducedRates.filterNot { it.country == Country.CAN },
            countryTaxTreatment = ProductCountryTaxTreatment(canada = canada),
        )
    }

    private fun validateReducedRatesForBrand(brandToken: Token<BRAND>, reducedRates: List<ReducedTaxRate>) {
        val eligibleRates = getEligibleReducedRatesForBrand(brandToken)
        if (!eligibleRates.containsAll(reducedRates)) {
            throw reducedTaxRateIsInvalidForBrand()
        }
    }

    private fun validateCountryTaxTreatmentForBrand(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        countryTaxTreatment: ProductCountryTaxTreatment,
        isReapply: Boolean,
    ) {
        val isStoredTreatment = countryTaxTreatment in getStoredCountryTaxTreatments(productToken)
        if (isReapply && isStoredTreatment) {
            return
        }
        if (!isStoredTreatment && !settings.get(brandToken, ENABLE_CANADA_PRODUCT_TAX_TREATMENT_EDITOR_261116)) {
            throw badRequest("Canada product tax treatments are not enabled for this brand")
        }
        if (CAN_0_CANADIAN_TAX !in internalBrandTaxRatesClient.getReducedRatesForBrand(brandToken)) {
            throw reducedTaxRateIsInvalidForBrand()
        }
    }

    private fun getStoredCountryTaxTreatments(productToken: Token<PRODUCT>): Set<ProductCountryTaxTreatment> {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionTaxProfileQueries.findAllByProductToken(session, productToken)
                .mapNotNullToSet { it.productTaxProfile?.countryTaxTreatment }
        }
    }

    private fun reducedTaxRateIsInvalidForBrand(): ProductValidationException {
        return ProductValidationException(
            type = REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND,
            debugMessage = stringTranslator.get(
                LocaleKey.ENGLISH,
                REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND.localizationKey,
            ),
        )
    }

    private fun getEligibleReducedRatesForBrand(brandToken: Token<BRAND>): List<ReducedTaxRate> {
        val eligibleCountries = transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            val shipFromCountry = dbBrand.shipsFrom ?: dbBrand.defaultShipsFromCountry
            setOfNotNull(shipFromCountry, dbBrand.basedIn)
        }
        if (eligibleCountries.isEmpty()) {
            throw badRequest("Could not obtain brand country")
        }

        return eligibleCountries.flatMap { ReducedTaxRate.getAllReducedTaxRates(it) }
    }

    private fun loadTaxProfilesForOptions(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductTaxProfileData> {
        // Replica is fine because this is a cache loading function.
        val taxProfilesByProductOptionToken = transactor.callReplicaReadOnly { session ->
            ProductOptionTaxProfileQueries.findTaxProfilesByProductOptionTokens(
                session = session,
                productOptionTokens = productOptionTokens,
            )
        }
        val missingProductOptionTokens = productOptionTokens - taxProfilesByProductOptionToken.keys
        // Need to include missing product options as standard profiles in cache
        return taxProfilesByProductOptionToken +
            missingProductOptionTokens.associateWith { ProductTaxProfileData.STANDARD }
    }

    private fun getReducedRatesFromTaxConfiguration(taxConfiguration: TaxConfiguration): List<ReducedTaxRate> {
        return taxConfiguration.countryRates.mapNotNull { (countryCode, rate) ->
            val country = Country.fromIsoCode(countryCode)
            if (country == null) {
                logger.error("Unable to parse reduced rate from ($countryCode, $rate)")
                return@mapNotNull null
            }

            val reducedRate = ReducedTaxRate.getAllReducedTaxRates(country).singleOrNull { it.rate == rate }
            if (reducedRate == null) {
                logger.error("Unable to parse reduced rate from ($countryCode, $rate)")
            }
            return@mapNotNull reducedRate
        }
    }

    /**
     * Makes an RPC to backend monolith which is the source of truth for this data.
     */
    private fun fetchProductTaxProfileHash(taxProfile: ProductTaxProfileData): String {
        check(!transactor.inTransaction()) { "Must be called outside of a transaction" }
        val request = InternalGetProductTaxProfileRequest(
            reducedRates = taxProfile.reducedRates.map { ProtoReducedTaxRate.valueOf(it.name) },
            countryTaxTreatment = taxProfile.countryTaxTreatment,
        )
        val response = internalProductTaxProfileClient.getProductTaxProfile(request)

        val reducedRatesHash = HashCode.fromString(response.reducedRatesHash!!).asBytes()
        val existingProfile = transactor.callPrimaryReadOnly { session ->
            ProductTaxProfileQueries.existsWithReducedRateHash(session, reducedRatesHash)
        }

        if (!existingProfile) {
            // If we don't already have the profile, we need to consume the event to update the cache.
            productTaxProfileEventConsumer.consume(response.toProductTaxProfileEvent())
        }

        return response.reducedRatesHash!!
    }
}
