package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries.MispricingEgregiousQueryMode
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MsrpDownrankEligibilityResolver
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementIssueDeadlines
import com.faire.catalogs.products.api.CatalogProductImageSelector
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.pagination.computePageCount
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.EgregiousFilter
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.data.product.pricing.ListMispricingIssuesResponse
import com.faire.proto.data.product.pricing.MispricingIssue
import com.faire.proto.data.product.pricing.MispricingIssue.MispricingIssueStatus
import com.faire.proto.data.product.pricing.ProductOptionWithMispricingIssue
import com.faire.proto.data.product.pricing.ProductWithMispricingIssues
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackResponse
import com.faire.proto.geo.GeoConstraint
import com.faire.settings.Settings
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.gson.reflect.TypeToken
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListMispricingIssuesService @Inject constructor(
    private val transactor: Transactor,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val clock: Clock,
    private val settings: Settings,
    private val feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory,
    private val feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory,
    private val catalogProductImageSelector: CatalogProductImageSelector,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
    private val marketCurrencyResolver: MispricingMarketCurrencyResolver,
) {
    fun listMispricingIssues(
        brandToken: Token<BRAND>,
        localeKey: LocaleKey,
        pageNumber: Int,
        pageSize: Int,
        issueStatuses: List<MispricingIssueStatus>,
        egregiousFilter: EgregiousFilter?,
        issueType: IssueType,
        geoConstraint: GeoConstraint?,
    ): ListMispricingIssuesResponse {
        val now = clock.currentDateTime()
        val capturedAtCutoff = now.minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())
        val dbIssueType = issueType.toDbIssueType()

        val requestedIssueStatuses = issueStatuses.ifEmpty { listOf(MispricingIssueStatus.PENDING) }
        requireRequest(
            requestedIssueStatuses.none {
                it == MispricingIssueStatus.REVIEW_REQUIRED || it == MispricingIssueStatus.INVALID
            },
        ) {
            "Mispricing issues cannot be filtered by REVIEW_REQUIRED or INVALID status."
        }
        val dbPricingIssueStatuses = requestedIssueStatuses.mapNotNull { it.toDbStatusOrNull() }.distinct()
        requireRequest(dbPricingIssueStatuses.isNotEmpty()) {
            "No supported mispricing issue statuses were provided."
        }
        val egregiousQueryMode = egregiousFilter.toEgregiousQueryMode(
            enforcementEnabled = settings.get(brandToken, BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525),
        )
        val referenceMsrpCurrency = geoConstraint?.let { marketCurrencyResolver.referenceMsrpCurrencyOf(it) }

        return transactor.callPrimaryReadOnly { session ->
            // Distinct-product pagination returns one product token per row; load every matching
            // suggested-price row for the paged products for the response payload.
            val productsWithPricingIssuesPage =
                ProductUniverseProductOptionPriceQueries.listDistinctProductTokensByBrandStatusesPaginated(
                    session = session,
                    brandToken = brandToken,
                    capturedAtCutoff = capturedAtCutoff,
                    statuses = dbPricingIssueStatuses,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                    egregiousQueryMode = egregiousQueryMode,
                    issueType = dbIssueType,
                    currency = referenceMsrpCurrency,
                )
            val totalProductCount = productsWithPricingIssuesPage.totalResults.toInt()
            val pageProductTokens = productsWithPricingIssuesPage.results

            val dbSuggestedPrices = ProductUniverseProductOptionPriceQueries.findByBrandTokenAndProductTokens(
                session = session,
                brandToken = brandToken,
                capturedAtCutoff = capturedAtCutoff,
                statuses = dbPricingIssueStatuses,
                productTokens = pageProductTokens,
                egregiousQueryMode = egregiousQueryMode,
                issueType = dbIssueType,
                currency = referenceMsrpCurrency,
            )

            val latestFeedbackBySuggestedPriceRowToken =
                loadLatestMispricingResolutionFeedbackBySuggestedPriceRow(
                    session = session,
                    suggestedPriceRowTokens = dbSuggestedPrices.mapToSet { it.token },
                )
            val openAppealSubmittedAt = MsrpViolationAppealQueries.findOpenAppealSubmittedAtByBrandTokens(
                session = session,
                brandTokens = setOf(brandToken),
            )[brandToken]
            val issueDeadlines = deadlineResolver.issueDeadlinesFor(session, brandToken)

            val dbSuggestedPricesByProduct = dbSuggestedPrices.groupBy { it.productToken }
            val productTokens = dbSuggestedPricesByProduct.keys.toSet()
            val dbProducts = ProductQueries.findByTokens(session, productTokens)
            val productsByToken = dbProducts.map { it.token }
                .zip(dynamoLocalizableWireAdapterFactory.create(localeKey).toWire(dbProducts))
                .toMap()

            val optionTokens = dbSuggestedPrices.mapToSet { it.productOptionToken }
            val dbOptions = ProductOptionQueries.findByTokens(session, optionTokens)
            val productOptionsByToken = dbOptions.map { it.token }
                .zip(dynamoLocalizableWireAdapterFactory.create(localeKey).toWire(dbOptions))
                .toMap()

            val productsWithIssues = pageProductTokens.mapNotNull { productToken ->
                val suggestedPriceRowsForProduct = dbSuggestedPricesByProduct[productToken] ?: return@mapNotNull null
                val product = productsByToken[productToken] ?: return@mapNotNull null
                toProductWithMispricingIssues(
                    productToken = productToken,
                    product = product,
                    suggestedPriceRowsForProduct = suggestedPriceRowsForProduct,
                    productOptionsByToken = productOptionsByToken,
                    includeProductUniverseProductOptionPriceToken = true,
                    latestFeedbackBySuggestedPriceRowToken = latestFeedbackBySuggestedPriceRowToken,
                    openAppealSubmittedAt = openAppealSubmittedAt,
                    issueDeadlines = issueDeadlines,
                    now = now,
                )
            }

            val pageCount = productsWithPricingIssuesPage.computePageCount()

            ListMispricingIssuesResponse(
                productsWithMispricingIssues = productsWithIssues,
                paginationData = PaginationData(
                    pageSize = pageSize.toLong(),
                    pageNumber = pageNumber.toLong(),
                    totalResults = totalProductCount.toLong(),
                    pageCount = pageCount,
                ),
                totalProductCount = totalProductCount,
            )
        }
    }

    /**
     * Loads the most recent mispricing-resolution feedback linked to each suggested price row.
     * A suggested price row is a [DbCatalogProductUniverseProductOptionPrice] (table `product_universe_product_option_prices`);
     * its [DbCatalogProductUniverseProductOptionPrice.token] is the join key in `mispricing_resolution_feedback_issues`.
     *
     * One native SQL query: window over `mispricing_resolution_feedback_issues`, join
     * `mispricing_resolution_feedbacks`, and return the fields needed for reject-reason wiring.
     */
    @Suppress("DoNotUseNativeQueries")
    private fun loadLatestMispricingResolutionFeedbackBySuggestedPriceRow(
        session: ReadSession,
        suggestedPriceRowTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, LatestMispricingResolutionFeedbackSnapshot> {
        if (suggestedPriceRowTokens.isEmpty()) return mapOf()

        val sql = """
            SELECT
                ranked.popp_token AS popp_token,
                f.reasons AS reasons,
                f.product_url AS product_url,
                f.text_reason AS text_reason
            FROM mispricing_resolution_feedbacks f
            INNER JOIN (
                SELECT
                    product_universe_product_option_price_token AS popp_token,
                    mispricing_resolution_feedback_token AS feedback_token,
                    ROW_NUMBER() OVER (
                        PARTITION BY product_universe_product_option_price_token
                        ORDER BY created_at DESC, mispricing_resolution_feedback_token DESC
                    ) AS rn
                FROM mispricing_resolution_feedback_issues
                WHERE product_universe_product_option_price_token IN (:tokens)
            ) ranked ON f.token = ranked.feedback_token AND ranked.rn = 1
        """.trimIndent()

        val rows = session.hibernateSession()
            .createNativeQuery(sql)
            .setParameterList("tokens", suggestedPriceRowTokens.map { it.id })
            .resultList

        return rows.mapNotNull { row ->
            val tuple = row as? Array<*> ?: return@mapNotNull null
            val poppTokenString = tuple[0] as? String ?: return@mapNotNull null
            val reasonsJson = tuple[1]?.toString()
            val productUrl = tuple[2] as? String
            val textReason = tuple[3] as? String
            val snapshot = LatestMispricingResolutionFeedbackSnapshot(
                reasons = parseMispricingResolutionReasonsJson(reasonsJson),
                productUrl = productUrl,
                textReason = textReason,
            )
            poppTokenString.toToken<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>() to snapshot
        }.toMap()
    }

    fun submitMispricingFeedback(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        reasons: List<MispricingFeedbackReason>,
        textReason: String?,
        productUrl: String?,
        productUniverseProductOptionPriceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> = listOf(),
    ): SubmitMispricingFeedbackResponse {
        val resolvedReasons = reasons
            .mapNotNull { CatalogMispricingResolutionReason.from(it) }
            .takeIf { it.isNotEmpty() }

        transactor.callPrimary { session ->
            val dbFeedback = feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = userToken,
                reasons = resolvedReasons,
                textReason = textReason,
                productUrl = productUrl,
            )

            if (productUniverseProductOptionPriceTokens.isEmpty()) return@callPrimary

            val dbPricingIssues = ProductUniverseProductOptionPriceQueries.findByBrandAndTokens(
                session = session,
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = productUniverseProductOptionPriceTokens,
            )

            if (dbPricingIssues.size != productUniverseProductOptionPriceTokens.size) {
                throw notFound("Some pricing issues cannot be found for this brand")
            }

            for (dbPricingIssue in dbPricingIssues) {
                feedbackIssueFactory.create(
                    session = session,
                    mispricingResolutionFeedbackToken = dbFeedback.token,
                    productUniverseProductOptionPriceToken = dbPricingIssue.token,
                )
            }
        }

        return SubmitMispricingFeedbackResponse()
    }

    private fun toProductWithMispricingIssues(
        productToken: Token<PRODUCT>,
        product: Product,
        suggestedPriceRowsForProduct: List<DbCatalogProductUniverseProductOptionPrice>,
        productOptionsByToken: Map<Token<PRODUCT_OPTION>, ProductOption>,
        includeProductUniverseProductOptionPriceToken: Boolean,
        latestFeedbackBySuggestedPriceRowToken:
        Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, LatestMispricingResolutionFeedbackSnapshot>,
        openAppealSubmittedAt: DateTime?,
        issueDeadlines: MsrpEnforcementIssueDeadlines,
        now: DateTime,
    ): ProductWithMispricingIssues {
        val optionTokensForProduct = suggestedPriceRowsForProduct.mapToSet { it.productOptionToken }
        val productOptionsForProduct = productOptionsByToken.filterKeys { it in optionTokensForProduct }

        val optionsWithIssues = suggestedPriceRowsForProduct.mapNotNull { dbSuggestedPrice ->
            val productOption = productOptionsForProduct[dbSuggestedPrice.productOptionToken] ?: return@mapNotNull null
            val latestFeedback = latestFeedbackBySuggestedPriceRowToken[dbSuggestedPrice.token]
            ProductOptionWithMispricingIssue(
                productOption = productOption,
                mispricingIssue = toMispricingIssueWire(
                    dbSuggestedPrice = dbSuggestedPrice,
                    includeProductUniverseProductOptionPriceToken = includeProductUniverseProductOptionPriceToken,
                    latestFeedback = latestFeedback,
                    appealSubmittedAt = openAppealSubmittedAt,
                    deadline = issueDeadlines.deadlineOf(dbSuggestedPrice.readyForActionsAt),
                    now = now,
                ),
            )
        }

        return ProductWithMispricingIssues(
            token = productToken.id,
            name = product.name,
            lifecycleState = product.lifecycleState!!,
            productOptionsWithMispricingIssue = optionsWithIssues,
            productImage = catalogProductImageSelector.selectProductImage(product),
        )
    }

    private fun toMispricingIssueWire(
        dbSuggestedPrice: DbCatalogProductUniverseProductOptionPrice,
        includeProductUniverseProductOptionPriceToken: Boolean,
        latestFeedback: LatestMispricingResolutionFeedbackSnapshot?,
        appealSubmittedAt: DateTime?,
        deadline: DateTime?,
        now: DateTime,
    ): MispricingIssue {
        val status = dbSuggestedPrice.status.toProto()
        val firstReason = latestFeedback?.reasons?.firstOrNull()
        val includeRejectDetails =
            (status == MispricingIssueStatus.REJECTED || status == MispricingIssueStatus.APPEALED) &&
                latestFeedback != null
        return MispricingIssue(
            referenceMsrp = dbSuggestedPrice.referenceMsrp,
            status = status,
            productUniverseProductOptionPriceToken = dbSuggestedPrice.token.id
                .takeIf { includeProductUniverseProductOptionPriceToken },
            rejectReason = firstReason?.toMispricingFeedbackReason().takeIf { includeRejectDetails },
            rejectReasonProductUrl = latestFeedback?.productUrl.takeIf { includeRejectDetails },
            rejectReasonText = latestFeedback?.textReason.takeIf { includeRejectDetails },
            isEgregious = dbSuggestedPrice.isEgregious,
            readyForActionsDueAt = deadline?.millis,
            source = MispricingIssueSourceMappings.toMispricingIssueSource(dbSuggestedPrice.source),
            isDownrankEligible = MsrpDownrankEligibilityResolver.isDownrankEligible(
                isEgregious = dbSuggestedPrice.isEgregious,
                status = dbSuggestedPrice.status,
                deadline = deadline,
                appealSubmittedAt = appealSubmittedAt,
                now = now,
            ),
            appealSubmittedAt = appealSubmittedAt?.millis,
        )
    }
}

internal data class LatestMispricingResolutionFeedbackSnapshot(
    val reasons: List<CatalogMispricingResolutionReason>?,
    val productUrl: String?,
    val textReason: String?,
)

private val gsonForMispricingResolutionReasons = Gson()
private val mispricingResolutionReasonsListJsonType =
    object : TypeToken<List<CatalogMispricingResolutionReason>>() {}.type

private fun parseMispricingResolutionReasonsJson(json: String?): List<CatalogMispricingResolutionReason>? {
    if (json.isNullOrBlank()) return null
    return try {
        gsonForMispricingResolutionReasons.fromJson(json, mispricingResolutionReasonsListJsonType)
    } catch (_: JsonSyntaxException) {
        null
    }
}

private fun MispricingIssueStatus.toDbStatusOrNull(): ProductUniverseProductOptionPriceStatus? = when (this) {
    MispricingIssueStatus.PENDING -> ProductUniverseProductOptionPriceStatus.PENDING
    MispricingIssueStatus.RESOLVED -> ProductUniverseProductOptionPriceStatus.RESOLVED
    MispricingIssueStatus.REJECTED -> ProductUniverseProductOptionPriceStatus.REJECTED
    MispricingIssueStatus.APPEALED -> ProductUniverseProductOptionPriceStatus.APPEALED
    MispricingIssueStatus.REVIEW_REQUIRED -> ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
    MispricingIssueStatus.INVALID -> ProductUniverseProductOptionPriceStatus.INVALID
    MispricingIssueStatus.STALE -> ProductUniverseProductOptionPriceStatus.STALE
    MispricingIssueStatus.MISPRICING_ISSUE_STATUS_UNKNOWN -> null
}

internal fun IssueType.toDbIssueType(): ProductUniverseProductOptionPriceIssueType = when (this) {
    IssueType.UNDERPRICED -> ProductUniverseProductOptionPriceIssueType.UNDERPRICED
    IssueType.OVERPRICED,
    IssueType.ISSUE_TYPE_UNKNOWN,
    -> ProductUniverseProductOptionPriceIssueType.OVERPRICED
}

internal fun EgregiousFilter?.toEgregiousQueryMode(
    enforcementEnabled: Boolean,
): MispricingEgregiousQueryMode {
    if (!enforcementEnabled) return MispricingEgregiousQueryMode.ALL_WITHIN_WINDOW

    return when (this) {
        EgregiousFilter.EGREGIOUS_ONLY -> MispricingEgregiousQueryMode.EGREGIOUS_WITHOUT_WINDOW
        EgregiousFilter.NON_EGREGIOUS_ONLY -> MispricingEgregiousQueryMode.NON_EGREGIOUS_WITHIN_WINDOW
        EgregiousFilter.BOTH,
        EgregiousFilter.EGREGIOUS_FILTER_UNKNOWN,
        null,
        -> MispricingEgregiousQueryMode.BOTH_WITH_EGREGIOUS_WITHOUT_WINDOW
    }
}

private fun ProductUniverseProductOptionPriceStatus.toProto(): MispricingIssueStatus = when (this) {
    ProductUniverseProductOptionPriceStatus.PENDING -> MispricingIssueStatus.PENDING
    ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED -> MispricingIssueStatus.REVIEW_REQUIRED
    ProductUniverseProductOptionPriceStatus.REJECTED -> MispricingIssueStatus.REJECTED
    ProductUniverseProductOptionPriceStatus.APPEALED -> MispricingIssueStatus.APPEALED
    ProductUniverseProductOptionPriceStatus.INVALID -> MispricingIssueStatus.INVALID
    ProductUniverseProductOptionPriceStatus.RESOLVED -> MispricingIssueStatus.RESOLVED
    ProductUniverseProductOptionPriceStatus.STALE -> MispricingIssueStatus.STALE
}
