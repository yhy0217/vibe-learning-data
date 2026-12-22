package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.address.toGeoConstraint
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAdditionalChargeAmount
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAdditionalChargeAmountTable
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.products.queries.isNotDeleted
import com.faire.common.TokenType.PRODUCT
import com.faire.common.applyIfNotEmpty
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.product.GeoSpecificPricing
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

/**
 * Repairs missing fees on active and inactive fields of non-deleted products. Only restores an unambiguous canonical
 * zero fee, or creates one when no history exists. Any non-zero history needs review because fee rows are reused
 * by geography and do not record which charges belonged to the last live set.
 */
@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@NotifyAfter("2027-01-31")
internal class RepairMissingCustomizationFeesBackfill @Inject constructor(
    private val chargeFactory: DbCatalogProductCustomizationAdditionalChargeAmount.Factory,
    private val geoSpecificPricing: GeoSpecificPricing,
) : YawnExposedEntityParametrizedBackfill<
    DbCatalogProduct,
    PRODUCT,
    RepairMissingCustomizationFeesBackfill.Parameters,
    >() {

    data class Parameters(
        @Description("Comma-separated product tokens for a pilot; empty covers all non-deleted products with missing fees")
        val productTokens: String = "",
    )

    override fun criteria(session: ReadSession, parameters: Parameters): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            isNotDeleted(product)
            applyIfNotEmpty(CustomizationBackfillParameterParser.parseTokens<PRODUCT>(parameters.productTokens)) {
                addIn(product.token, it)
            }
            addExists(DbCatalogProductCustomizationTable.forSubQuery()) { customization ->
                addEq(customization.productToken, product.token)
                addNotExists(DbCatalogProductCustomizationAdditionalChargeAmountTable.forSubQuery()) { fee ->
                    addEq(fee.productCustomization.foreignKey, customization.id)
                    addEq(fee.deleted, false)
                }
            }
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        if (entity.states.isDeleted) return
        if (!dryRun) session.lockForUpdate(entity)

        val customizationsWithoutLiveFees = entity.getCustomizationsIncludingInactive()
            .filter { it.additionalChargeAmounts.isEmpty() }
        if (customizationsWithoutLiveFees.isEmpty()) return

        val currency by lazy { BrandQueries.findByTokenOrNull(session, entity.brandToken)?.shopCurrency }
        for (customization in customizationsWithoutLiveFees) {
            if (customization.allAdditionalChargeAmounts.any { it.chargeAmount.amountCents != 0L }) {
                customization.report(dryRun, Outcome.SKIPPED_NON_ZERO_HISTORY)
                continue
            }
            val shopCurrency = currency
            if (shopCurrency == null) {
                customization.report(dryRun, Outcome.SKIPPED_MISSING_BRAND)
                continue
            }
            repairZeroFee(session, customization, shopCurrency, dryRun)
        }
    }

    private fun repairZeroFee(
        session: WriteSession,
        customization: DbCatalogProductCustomization,
        currency: CurrencyUnit,
        dryRun: Boolean,
    ) {
        val geoConstraint = geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnit(currency)?.toGeoConstraint()
        if (geoConstraint == null) {
            customization.report(dryRun, Outcome.SKIPPED_UNSUPPORTED_CURRENCY)
            return
        }

        val storedFeeRows = customization.allAdditionalChargeAmounts
        val zero = moneyOf(0L, currency)
        if (storedFeeRows.isEmpty()) {
            customization.report(dryRun, Outcome.INSERT_ZERO)
            if (!dryRun) chargeFactory.create(session, geoConstraint, zero, customization)
            return
        }

        val canonical = storedFeeRows.singleOrNull { it.geoConstraint == geoConstraint }
        if (canonical == null || canonical.chargeAmount != zero) {
            customization.report(dryRun, Outcome.SKIPPED_NO_UNAMBIGUOUS_CANONICAL_ZERO)
            return
        }

        customization.report(dryRun, Outcome.RESTORE_ZERO)
        if (!dryRun) {
            canonical.deleted = false
            session.update(canonical)
        }
    }

    private fun DbCatalogProductCustomization.report(dryRun: Boolean, outcome: Outcome) {
        logger.info(
            "Missing customization fee backfill decision",
            CustomLogDetails.metadata(
                "productToken" to productToken.id,
                "customizationToken" to token.id,
                "active" to active,
                "dryRun" to dryRun,
                "outcome" to outcome.name,
            ),
        )
    }

    private enum class Outcome {
        INSERT_ZERO,
        RESTORE_ZERO,
        SKIPPED_NON_ZERO_HISTORY,
        SKIPPED_MISSING_BRAND,
        SKIPPED_UNSUPPORTED_CURRENCY,
        SKIPPED_NO_UNAMBIGUOUS_CANONICAL_ZERO,
    }
}
