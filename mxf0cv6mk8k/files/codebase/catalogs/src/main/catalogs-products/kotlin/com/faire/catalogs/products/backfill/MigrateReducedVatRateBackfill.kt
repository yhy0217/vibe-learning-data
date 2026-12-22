package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.address.Country
import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfileTable
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.products.service.ReducedTaxRateCountryReplacer
import com.faire.common.ProductTaxProfileData
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.Product
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnSubQueryRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Backfill to migrate products from an old reduced VAT rate to a new reduced VAT rate.
 *
 * This is used when governments update reduced VAT rates (e.g., Lithuania 9% → 12%).
 * The backfill finds all products using the old rate and updates them to use the new rate.
 *
 * Usage:
 * 1. Add the new reduced rate enum value in a separate PR
 * 2. Run this backfill to migrate products
 * 3. Mark the old rate as deprecated in a separate PR
 */
@Singleton
@TagProductArea(ProductArea.TAXES)
@NeverNotify
internal class MigrateReducedVatRateBackfill @Inject internal constructor(
    private val productTaxProfileManager: ProductTaxProfileManager,
    private val transactor: Transactor,
) : YawnExposedEntityParametrizedBackfill<DbCatalogProduct, PRODUCT, MigrateReducedVatRateBackfill.Parameters>() {

    /**
     * Parameters for migrating products from an old reduced VAT rate to a new reduced VAT rate.
     *
     * Used when governments update reduced VAT rates (e.g., Lithuania 9% → 12%).
     */
    data class Parameters(
        @Description("ISO 3166-1 alpha-3 country code (e.g., LTU, AUT, CHE)")
        val countryCode: String,
        @Description("Name of the old reduced tax rate enum (e.g., LTU_9_VAT)")
        val oldReducedRateName: String,
        @Description("Name of the new reduced tax rate enum (e.g., LTU_12_VAT)")
        val newReducedRateName: String,
    ) {
        val country: Country
            get() = Country.fromIsoCode(countryCode)
                ?: throw IllegalArgumentException("Invalid country code: $countryCode")

        val oldReducedRate: ReducedTaxRate
            get() = ReducedTaxRate.valueOf(oldReducedRateName)

        val newReducedRate: ReducedTaxRate
            get() = ReducedTaxRate.valueOf(newReducedRateName)
    }

    override fun runBatch(keys: List<Token<PRODUCT>>, config: BackfillConfig<Parameters>) {
        val parameters = config.parameters
        validateParameters(parameters)

        val optionTokensByProduct = transactor.callReplicaReadOnly { session ->
            keys.associateWith { productToken ->
                ProductQueries.findByToken(session, productToken).getNonDeletedOptions().map { it.token }
            }
        }
        val profilesByOption = productTaxProfileManager.getTaxProfilesForOptions(
            optionTokensByProduct.values.flatten(),
        )

        for (productToken in keys) {
            val optionTokens = optionTokensByProduct.getValue(productToken)
            val existingProfile = optionTokens.firstOrNull()
                ?.let { optionToken -> profilesByOption.getValue(optionToken) }
                ?: ProductTaxProfileData.STANDARD
            val existingRates = existingProfile.reducedRates
            val nextRates = ReducedTaxRateCountryReplacer.replaceCountryRate(
                existingRates = existingRates,
                oldRate = parameters.oldReducedRate,
                newRate = parameters.newReducedRate,
            )
            if (nextRates == existingRates || nextRates.isEmpty()) {
                continue
            }
            val newTaxConfiguration = existingProfile.copy(reducedRates = nextRates).toTaxConfiguration()
                ?: error("Tax profile with reduced rates $nextRates resolved to no tax configuration")
            logger.info("[Dry run: ${config.dryRun}]: Would migrate product $productToken to new tax configuration $newTaxConfiguration")
            if (config.dryRun) continue
            productTaxProfileManager.setProductTaxProfile(productToken, newTaxConfiguration)
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
    }

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val productTokensSubquery = Yawn.createProjectedDetachedCriteria(DbCatalogProductOptionTaxProfileTable) { taxProfiles ->
            val productOptions = join(taxProfiles.productOption)
            val productTaxProfiles = join(taxProfiles.productTaxProfile)
            val productTaxProfileEntries = join(productTaxProfiles._productTaxProfileEntries)

            addEq(productTaxProfileEntries.reducedTaxRate, parameters.oldReducedRate)
            addNotEq(productOptions.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)

            project(productOptions.productToken)
        }.distinct()

        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            add(YawnSubQueryRestrictions.`in`(product.token, productTokensSubquery))
        }
    }

    private fun validateParameters(parameters: Parameters) {
        require(parameters.oldReducedRate.country == parameters.country) {
            "Old reduced rate ${parameters.oldReducedRate} is not for country ${parameters.country}"
        }
        require(parameters.newReducedRate.country == parameters.country) {
            "New reduced rate ${parameters.newReducedRate} is not for country ${parameters.country}"
        }
        require(parameters.oldReducedRate != parameters.newReducedRate) {
            "Old and new reduced rates must be different"
        }
        require(!parameters.newReducedRate.isDeprecated) {
            "New reduced rate ${parameters.newReducedRate} is deprecated"
        }
    }
}
