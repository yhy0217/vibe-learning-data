package com.faire.shop_integration.faire.brand.sync.price

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.converters.ShopifyToFaireProductPriceConverter
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.faire.brand.catalog.toDataObject
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Action.CREATE_OR_UPDATE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.DataStream.PRICE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Direction.PUSH
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private val TRY_LATER_DURATION = 30.seconds
private val SYNCHRONIZE_LOCK_DURATION_MAX = 2.minutes
private val CLIENT_ERROR_HTTP_CODES = 400..499
private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)

internal data class FaireBrandPricePusherJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val faireProductId: Id<DbFaireBrandProduct>?,
    val optionMatchIds: Set<Id<DbBrandProductOptionMatch>>,
    val preserveMarginOnFaire: Boolean = true,

    /**
     * The margin to preserve on Faire. When null, the currently configured margin is used.
     * This is important when the user changes the margin in Shopify and wants to update the prices in Faire.
     *
     * This parameter is irrelevant if [preserveMarginOnFaire] is false.
     */
    val marginToPreserveOnFaire: PriceConversionSetting? = null,

    /**
     * If true, the prices are pushed only if price sync is enabled for the brand.
     */
    val pushPricesOnlyIfPriceSyncIsOn: Boolean = true,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    @VisibleForTesting
    val lockName: String = "${javaClass.simpleName}::$identifierToken::$faireProductId"
}

@OperationalDoc(
    purpose = """
        <Fill: WHAT and WHY, and where this fits in the relevant user journey>
    """,
    failureImpact = """
        <Fill: User impact of failure. Will this get automatically retried, do users see errors,
        is there financial or downstream data impact?
        If a new engineer was responding to a ticket or page for this job failing, what would be
        important for them to know?>
    """,
)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@Singleton
internal class FaireBrandPricePusherJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val shopifyToFaireProductPriceConverter: ShopifyToFaireProductPriceConverter,
    private val jobLocker: JobLocker,
    private val shopifyProductCaseSizeResolver: ShopifyProductCaseSizeResolver,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireBrandPricePusherJob>() {

    override fun handleInTokenScope(job: FaireBrandPricePusherJob): JobRun {
        return jobLocker.getLockAndDoWork(
            lockName = job.lockName,
            lockDuration = SYNCHRONIZE_LOCK_DURATION_MAX,
            handleNotAcquired = { reason ->
                JobRun.tryLater(
                    message = reason,
                    duration = TRY_LATER_DURATION.toJavaDuration(),
                )
            },
        ) {
            handleAfterAcquiringLock(job)
        }
    }

    /**
     * for each one of them find any product_matches
     * send the updates
     * log if the update succeeded
     */
    private fun handleAfterAcquiringLock(job: FaireBrandPricePusherJob): JobRun {
        val priceUpdatesByProductToken = try {
            getPriceUpdatesByProductToken(job)
        } catch (e: IllegalStateException) {
            // This exception is thrown when neither the wholesale or the retail price percentage
            // in the price conversion setting percentages is 100. Currently there is no existing data or flow that would
            // cause this exception to be thrown. However, if this exception is thrown, it means we have invalid data
            // stored in the database. In this case, we abort the job without retry.
            return JobRun.abort(e.message)
        } ?: return JobRun.skip("Price sync not enabled")

        SynchronizationMetric.record(
            value = priceUpdatesByProductToken.size,
            labels = SynchronizationMetric.getSyncLabelsForFaire(
                dataStream = PRICE,
                direction = PUSH,
                action = CREATE_OR_UPDATE,
                posIntegrationSource = brandLinkScoping.posSource,
            ),
        )

        logger.filteredInfo(brandLinkScoping.faireBrandToken) {
            // log a map of the product tokens to product options that we will update
            priceUpdatesByProductToken.mapValues { (_, productOptionsToPrices) ->
                productOptionsToPrices.keys
            }.toString()
        }

        for ((productToken, pricesByToken) in priceUpdatesByProductToken) {
            val catalogsOptionPrices = pricesByToken.mapKeys { (token, _) -> token.id }
            val catalogsRequest = InternalUpdateProductOptionPricesRequest(
                productToken = productToken.id,
                optionPrices = catalogsOptionPrices,
            )
            try {
                catalogsServiceClient.internalUpdateProductOptionPrices(catalogsRequest)
            } catch (e: ApiFailureException) {
                if (!isRejectedByCatalogs(e)) throw e
                return JobRun.abort(
                    message = "Catalogs rejected the price update for product $productToken on brand link " +
                        "${brandLinkScoping.brandLinkToken} (${e.failure.httpCode}): ${e.failure.message}",
                    cause = e,
                )
            }
        }

        return JobRun.done()
    }

    private fun isRejectedByCatalogs(exception: ApiFailureException): Boolean {
        val httpCode = exception.failure.httpCode ?: return false
        return !exception.shouldRetry && httpCode in CLIENT_ERROR_HTTP_CODES
    }

    private fun getPriceUpdatesByProductToken(
        job: FaireBrandPricePusherJob,
    ): Map<
        Token<PRODUCT>,
        Map<Token<PRODUCT_OPTION>, InternalProductOptionPricesUpdate>,
        >? {
        return transactor.callReplicaReadOnly { session ->
            ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(session, brandLinkScoping.brandLinkToken)

            val priceSyncInfo = BrandLinkQueries.getPriceSyncInfoById(session, brandLinkScoping.brandLinkId)
            if (job.pushPricesOnlyIfPriceSyncIsOn && priceSyncInfo.pushPrices != true) {
                return@callReplicaReadOnly null
            }

            val dbPriceConversionSetting = priceSyncInfo.priceConversionSetting

            val faireBrandToken = brandLinkScoping.faireBrandToken
            logger.filteredInfo(faireBrandToken) {
                "Pushing prices to Faire with price conversion setting ${dbPriceConversionSetting.toDataObject()} for brand " +
                    "link ${brandLinkScoping.brandLinkId}"
            }

            val dbBrandLink = session.load<DbBrandLink>(brandLinkScoping.brandLinkId)

            val skipDerivedPrice =
                priceSyncInfo.ongoingPriceSyncBehavior == DbBrandLink.OngoingPriceSyncBehavior.SOT_ONLY_SYNCING

            val dbBrandProductOptionMatches = BrandProductOptionMatchQueries.findByIds(session, job.optionMatchIds)
            val priceUpdatesByProductToken =
                mutableMapOf<Token<PRODUCT>, MutableMap<Token<PRODUCT_OPTION>, InternalProductOptionPricesUpdate>>()

            for (dbBrandProductOptionMatch in dbBrandProductOptionMatches) {
                val dbPosProductOption = dbBrandProductOptionMatch.pos_product_option

                if (dbBrandProductOptionMatch.match_status != MATCHED) {
                    logger.warn(
                        "Job skipped for option match ${dbBrandProductOptionMatch.id} " +
                            "with match status ${dbBrandProductOptionMatch.match_status}",
                    )
                    continue
                }
                if (dbPosProductOption == null) {
                    logger.warn("Job skipped for option match ${dbBrandProductOptionMatch.id} without pos_product_option")
                    continue
                }

                val dbFaireBrandProductOption = dbBrandProductOptionMatch.faire_product_option

                val caseSizeDivisor = shopifyProductCaseSizeResolver.resolve(
                    shopifySellingMethod = dbBrandLink.shopifySellingMethod,
                    faireProductUnitMultiplier = dbFaireBrandProductOption.product.unitMultiplier,
                    defaultCaseSize = dbBrandLink.defaultCaseSize.toLong(),
                )

                val currencyToPercentages = shopifyToFaireProductPriceConverter.getCurrencyToPercentagesMap(
                    session = session,
                    faireBrandToken = faireBrandToken,
                    dbFaireBrandProductOptionPrices = dbFaireBrandProductOption.prices,
                    priceConversionSetting = dbPriceConversionSetting.toDataObject(),
                    preserveMarginOnFaire = job.preserveMarginOnFaire,
                    marginToPreserveOnFaire = job.marginToPreserveOnFaire,
                )

                val fairePrice = if (skipDerivedPrice) {
                    shopifyToFaireProductPriceConverter.toFairePriceUpdateSotOnly(
                        session = session,
                        currencyToPercentages = currencyToPercentages,
                        dbPosProductOption = dbPosProductOption,
                        dbFaireBrandProductOptionPrices = dbFaireBrandProductOption.prices,
                        priceConversionSetting = dbPriceConversionSetting.toDataObject(),
                        caseSizeDivisor = caseSizeDivisor,
                    )
                } else {
                    shopifyToFaireProductPriceConverter.toFairePriceUpdate(
                        session = session,
                        currencyToPercentages = currencyToPercentages,
                        dbPosProductOption = dbPosProductOption,
                        caseSizeDivisor = caseSizeDivisor,
                    )
                }

                val productOptionToken = dbBrandProductOptionMatch.faire_product_option.token

                val productToken = dbFaireBrandProductOption.productToken
                val productOptionTokensToPrices = priceUpdatesByProductToken.computeIfAbsent(productToken) { mutableMapOf() }
                productOptionTokensToPrices[productOptionToken] = fairePrice
            }

            priceUpdatesByProductToken
        }
    }
}
