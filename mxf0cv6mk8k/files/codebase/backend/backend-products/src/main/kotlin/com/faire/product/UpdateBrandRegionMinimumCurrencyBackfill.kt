// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.address.RetailerRegions
import com.faire.brand.BrandQueries
import com.faire.brand.DbBrandMinimum
import com.faire.brand.DbBrandMinimumTable
import com.faire.brand.DbBrandTable
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.roundUpToNearest5MinorUnits
import com.faire.money.MoneyChanger
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOP_CURRENCY)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOP_CURRENCY)
@NeverNotify
internal class UpdateBrandRegionMinimumCurrencyBackfill @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val brandCatalogCurrencyProvider: BrandCatalogCurrencyProvider,
) : YawnBackfill<DbBrandMinimum>() {

    override fun backfill(session: WriteSession, entity: DbBrandMinimum, dryRun: Boolean) {
        val brandToken = entity.brand.token
        val dbBrand = BrandQueries.findByToken(session, brandToken)
        val shopCurrency = dbBrand.shopCurrency

        val existingFirstOrderMinimumAmount = entity.firstOrderMinimumAmount
        val existingReorderMinimumAmount = entity.reorderMinimumAmount

        if (existingFirstOrderMinimumAmount != null) {
            val newFirstOrderMinimumAmount = moneyChanger
                .convert(existingFirstOrderMinimumAmount, shopCurrency)
                .roundUpToNearest5MinorUnits()

            if (!dryRun) {
                entity.firstOrderMinimumAmountCents = newFirstOrderMinimumAmount.amountCents
            }

            logger.info(
                "Updating firstOrderMinimumAmount on brand $brandToken for ${entity.retailerRegion} "
                    + "from: ${existingFirstOrderMinimumAmount.currency}"
                    + "to: $shopCurrency. [dryRun: $dryRun]",
            )
        }

        if (existingReorderMinimumAmount != null) {
            val newReorderMinimumAmount = moneyChanger
                .convert(existingReorderMinimumAmount, shopCurrency)
                .roundUpToNearest5MinorUnits()

            if (!dryRun) {
                entity.reorderMinimumAmountCents = newReorderMinimumAmount.amountCents
            }

            logger.info(
                "Updating reorderMinimumAmount on brand $brandToken for ${entity.retailerRegion} "
                    + "from: ${existingReorderMinimumAmount.currency}"
                    + "to: $shopCurrency. [dryRun: $dryRun]",
            )
        }

        if (!dryRun) {
            entity.currency = shopCurrency
            session.update(entity)

            // Invalidate cache for this brand
            brandCatalogCurrencyProvider.invalidateCache(brandToken)
        }

        logger.warn(
            "Updating currency on brand $brandToken for ${entity.retailerRegion} "
                + "from: ${entity.currency}"
                + "to: $shopCurrency. [dryRun: $dryRun]",
        )
    }

    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbBrandMinimum, *> {
        // Find brand minimums for Switzerland and Norway where currency doesn't match the brand's shop currency
        // Since DbBrandMinimum.brand is now DbBrandReferenceById (which doesn't have shopCurrency),
        // we use a correlated subquery to join to DbBrand and compare shopCurrency.
        return session.createYawnCriteria(DbBrandMinimumTable) { minimums ->
            // Need to join to brand in the outer query to access brand.token for correlation
            val brandRef = join(minimums.brand)

            addExists(DbBrandTable.forSubQuery()) { brands ->
                // Correlation: Compare outer query's brand token to subquery's brand token
                addEq(brands.token, brandRef.token)
                // Check that shop currency doesn't match the minimum's currency
                addNotEq(brands.shopCurrency, minimums.currency)
            }

            addIn(minimums.country, SWITZERLAND_AND_NORWAY_COUNTRIES)
        }
    }
}

private val SWITZERLAND_AND_NORWAY_COUNTRIES = listOfNotNull(
    RetailerRegions.CHE_RETAILER_REGION.country,
    RetailerRegions.NOR_RETAILER_REGION.country,
)
    .mapNotNull { Country.fromIsoCode(it) }
