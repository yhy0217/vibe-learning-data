package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.converters.ShopifyToFaireProductPriceConverter
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.catalog.toDataObject
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.OngoingPriceSyncBehavior
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal sealed interface PriceExpectationSnapshot {
    data class Loaded(val options: List<OptionPriceExpectation>) : PriceExpectationSnapshot

    data class Unavailable(val reason: String) : PriceExpectationSnapshot
}

/**
 * [expected] is what the price settings alone produce. [push] is what an ongoing price push would send now, which
 * also keeps the Faire-side margin and, under SOT_ONLY_SYNCING, the non-source-of-truth price.
 */
internal data class OptionPriceExpectation(
    val posOptionId: Id<DbPosProductOption>,
    val expected: PriceComputation,
    val push: PriceComputation,
)

internal sealed interface PriceComputation {
    data class Computed(val prices: List<CurrencyPrice>) : PriceComputation

    data class Failed(val reason: String) : PriceComputation
}

internal data class CurrencyPrice(
    val currencyCode: String,
    val wholesaleMinor: Long,
    val retailMinor: Long,
) {
    companion object {
        fun from(price: InternalProductOption.Price): CurrencyPrice? {
            return CurrencyPrice(
                currencyCode = price.wholesalePrice?.currency ?: price.retailPrice?.currency ?: return null,
                wholesaleMinor = price.wholesalePrice?.amountCents ?: return null,
                retailMinor = price.retailPrice?.amountCents ?: return null,
            )
        }
    }
}

/**
 * Dry-runs [ShopifyToFaireProductPriceConverter] the way FaireBrandPricePusherJobHandler does, on the stored Shopify
 * prices and the brand link's settings. The converter reads the brand from [BrandLinkScoping], so it runs inside the
 * active brand link's scope; it only reads.
 */
@Singleton
internal class PriceExpectationSectionLoader @Inject constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val priceConverter: ShopifyToFaireProductPriceConverter,
    private val caseSizeResolver: ShopifyProductCaseSizeResolver,
) : DiagnosticSectionLoader<PriceExpectationSnapshot> {
    override val section: DiagnosticSection<PriceExpectationSnapshot> = DiagnosticSections.PRICE_EXPECTATION

    override val dependsOn: Set<DiagnosticSection<*>> = setOf(
        DiagnosticSections.BRAND_LINKS,
        DiagnosticSections.PRODUCT_MATCHES,
        DiagnosticSections.SYNC_SETTINGS,
    )

    override fun load(context: DiagnosticContext): PriceExpectationSnapshot {
        val activeBrandLink = checkNotNull(context[DiagnosticSections.BRAND_LINKS].activeBrandLink) {
            "The sync settings section applies only with one active brand link"
        }
        val matchedByPosOptionId = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireOptionsByPosOptionId
        return try {
            brandLinkScoping.inTokenScopedContext(activeBrandLink.token, useReplica = true) {
                transactor.callReplicaReadOnly { session ->
                    val dbBrandLink = session.load<DbBrandLink>(activeBrandLink.id)
                    val dbFaireOptionsByToken = FaireBrandProductOptionQueries
                        .findByTokens(session, matchedByPosOptionId.values.map { it.token })
                        .associateBy { it.token }
                    val dbPosOptionsById = PosProductOptionQueries.findByIds(session, matchedByPosOptionId.keys)
                        .associateBy { it.id }
                    PriceExpectationSnapshot.Loaded(
                        matchedByPosOptionId.mapNotNull { (posOptionId, faireOption) ->
                            val dbPosOption = dbPosOptionsById[posOptionId] ?: return@mapNotNull null
                            dbFaireOptionsByToken[faireOption.token]?.let { dbFaireOption ->
                                expect(session, dbBrandLink, dbPosOption, dbFaireOption)
                            }
                        },
                    )
                }
            }
        } catch (e: Exception) {
            PriceExpectationSnapshot.Unavailable("Price dry run threw ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun expect(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        dbPosOption: DbPosProductOption,
        dbFaireOption: DbFaireBrandProductOption,
    ): OptionPriceExpectation {
        val priceConversionSetting = dbBrandLink.price_conversion_settings.toDataObject()
        val caseSizeDivisor = caseSizeResolver.resolve(
            shopifySellingMethod = dbBrandLink.shopifySellingMethod,
            faireProductUnitMultiplier = dbFaireOption.product.unitMultiplier,
            defaultCaseSize = dbBrandLink.defaultCaseSize.toLong(),
        )

        fun percentages(preserveMarginOnFaire: Boolean) = priceConverter.getCurrencyToPercentagesMap(
            session = session,
            faireBrandToken = dbBrandLink.faire_brand.token,
            dbFaireBrandProductOptionPrices = dbFaireOption.prices,
            priceConversionSetting = priceConversionSetting,
            preserveMarginOnFaire = preserveMarginOnFaire,
        )

        return OptionPriceExpectation(
            posOptionId = dbPosOption.id,
            expected = compute {
                priceConverter.convertPricesWithShopCurrenciesCoverageCheck(
                    session = session,
                    currencyToPercentages = percentages(preserveMarginOnFaire = false),
                    dbPosProductOption = dbPosOption,
                    caseSizeDivisor = caseSizeDivisor,
                )
            },
            push = compute {
                val currencyToPercentages = percentages(preserveMarginOnFaire = true)
                val update = if (dbBrandLink.ongoingPriceSyncBehavior == OngoingPriceSyncBehavior.SOT_ONLY_SYNCING) {
                    priceConverter.toFairePriceUpdateSotOnly(
                        session = session,
                        currencyToPercentages = currencyToPercentages,
                        dbPosProductOption = dbPosOption,
                        dbFaireBrandProductOptionPrices = dbFaireOption.prices,
                        priceConversionSetting = priceConversionSetting,
                        caseSizeDivisor = caseSizeDivisor,
                    )
                } else {
                    priceConverter.toFairePriceUpdate(
                        session = session,
                        currencyToPercentages = currencyToPercentages,
                        dbPosProductOption = dbPosOption,
                        caseSizeDivisor = caseSizeDivisor,
                    )
                }
                update.prices
            },
        )
    }

    private fun compute(prices: () -> List<InternalProductOption.Price>): PriceComputation = try {
        PriceComputation.Computed(prices().mapNotNull { CurrencyPrice.from(it) })
    } catch (e: Exception) {
        PriceComputation.Failed("${e.javaClass.simpleName}: ${e.message}")
    }
}
