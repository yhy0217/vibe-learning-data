package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.video.ImportProductVideoRequest
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.exception.PosLinkNotFoundException
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLProductVideoClient
import com.faire.shop_integration.syncpos.shopify.client.ShopifyMissingAccessScopeResolver
import com.faire.shop_integration.syncpos.shopify.client.ShopifyReadyProductVideo
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

private val logger = Logger.getLogger(ProductArea.VIDEOS)

private sealed interface FetchResult {
    data class Fetched(val videosByProductId: Map<Long, List<ShopifyReadyProductVideo>>) : FetchResult
    data class LinkUnusable(val outcome: VideoImportOutcome) : FetchResult
    data object Failed : FetchResult
}

@Singleton
internal class ShopifyProductVideoLinkImporter @Inject constructor(
    private val posLinkScoping: PosLinkScoping,
    private val videoClient: ShopifyGraphQLProductVideoClient,
    private val brandFaireInternalClient: BrandFaireInternalClient,
) {
    private val unusableLinkKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun importForLink(
        posLinkToken: Token<RETAILER_POS_LINK>,
        candidates: List<VideoImportCandidate>,
        importBatchId: String,
        limits: ShopifyProductVideoSelector.Limits,
        counter: VideoImportOutcomeCounter,
    ) {
        val linkKey = "$importBatchId:${posLinkToken.id}"
        if (linkKey in unusableLinkKeys) {
            counter.add(VideoImportOutcome.SKIPPED_PRODUCT_LINK_ALREADY_UNUSABLE, candidates.size)
            return
        }

        val credentials = try {
            posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) { posLinkScoping.posCredentials }
        } catch (e: PosLinkNotFoundException) {
            markLinkUnusable(linkKey, posLinkToken, VideoImportOutcome.LINK_INACTIVE, candidates, counter, e)
            return
        }

        val chunks = candidates.chunked(ShopifyGraphQLProductVideoClient.MAX_PRODUCT_IDS)
        for ((index, chunk) in chunks.withIndex()) {
            val remainingProductCount = chunks.drop(index).sumOf { it.size }
            when (val result = fetchVideos(credentials, chunk)) {
                is FetchResult.Fetched -> {
                    counter.add(VideoImportOutcome.SHOPIFY_PRODUCT_BATCH_FETCHED)
                    importChunk(chunk, result.videosByProductId, importBatchId, limits, counter)
                }

                is FetchResult.LinkUnusable -> {
                    unusableLinkKeys += linkKey
                    counter.add(result.outcome)
                    counter.add(VideoImportOutcome.SKIPPED_PRODUCT_AFTER_FETCH_FAILURE, remainingProductCount)
                    logger.warn(
                        "Shopify link is unusable for video import; skipping its remaining products",
                        mapOf(
                            "posLinkToken" to posLinkToken,
                            "outcome" to result.outcome,
                            "skippedProducts" to remainingProductCount,
                        ),
                    )
                    return
                }

                FetchResult.Failed -> {
                    counter.add(VideoImportOutcome.SHOPIFY_PRODUCT_BATCH_FAILED)
                    counter.add(VideoImportOutcome.SKIPPED_PRODUCT_AFTER_FETCH_FAILURE, remainingProductCount)
                    return
                }
            }
        }
    }

    private fun fetchVideos(credentials: PosCredentials, chunk: List<VideoImportCandidate>): FetchResult {
        return try {
            FetchResult.Fetched(
                videoClient.getReadyProductVideos(credentials, chunk.map { it.shopifyProductId }),
            )
        } catch (e: ApiFailureException) {
            when (e.failure.reason) {
                ApiFailureReason.UNAUTHORIZED -> FetchResult.LinkUnusable(VideoImportOutcome.LINK_UNAUTHORIZED)
                ApiFailureReason.INSUFFICIENT_PERMISSION ->
                    FetchResult.LinkUnusable(VideoImportOutcome.LINK_MISSING_ACCESS_SCOPE)
                ApiFailureReason.NOT_FOUND, ApiFailureReason.PAYMENT_REQUIRED ->
                    FetchResult.LinkUnusable(VideoImportOutcome.LINK_SHOP_UNAVAILABLE)
                ApiFailureReason.NETWORK_ERROR,
                ApiFailureReason.INTERNAL_SERVER_ERROR,
                ApiFailureReason.SERVICE_UNAVAILABLE_ERROR,
                ApiFailureReason.GATEWAY_TIMEOUT,
                ApiFailureReason.RATE_LIMITED,
                ApiFailureReason.WEIRD_INTERNAL_ISSUE_RESPONSE,
                ApiFailureReason.CONFLICT,
                ApiFailureReason.TOKEN_REFRESH_RETRYABLE,
                ApiFailureReason.PARSING_ERROR,
                ApiFailureReason.BAD_REQUEST,
                ApiFailureReason.UNPROCESSABLE_ENTITY,
                ApiFailureReason.VERSION_MISMATCH,
                ApiFailureReason.UNEXPECTED_RESPONSE,
                ApiFailureReason.UNTRACKED_INVENTORY,
                ApiFailureReason.BUSINESS_LOGIC_OTHER,
                ApiFailureReason.WEBHOOK_ALREADY_EXISTS,
                ApiFailureReason.PRODUCT_EXISTS_IN_COLLECTION,
                ApiFailureReason.TOKEN_REFRESH_FAILED,
                -> failedFetch(e, chunk)
            }
        } catch (e: GraphQLError) {
            if (ShopifyMissingAccessScopeResolver.isAccessDenied(e)) {
                FetchResult.LinkUnusable(VideoImportOutcome.LINK_MISSING_ACCESS_SCOPE)
            } else {
                failedFetch(e, chunk)
            }
        }
    }

    private fun failedFetch(e: Exception, chunk: List<VideoImportCandidate>): FetchResult {
        logger.warn(
            throwable = e,
            message = "Failed to fetch Shopify product videos; not retrying",
            metadata = mapOf(
                "posLinkToken" to chunk.first().posLinkToken,
                "productCount" to chunk.size,
            ),
        )
        return FetchResult.Failed
    }

    private fun importChunk(
        chunk: List<VideoImportCandidate>,
        videosByProductId: Map<Long, List<ShopifyReadyProductVideo>>,
        importBatchId: String,
        limits: ShopifyProductVideoSelector.Limits,
        counter: VideoImportOutcomeCounter,
    ) {
        for (candidate in chunk) {
            val videos = videosByProductId[candidate.shopifyProductId]
            if (videos == null) {
                counter.add(VideoImportOutcome.SHOPIFY_PRODUCT_MISSING)
                continue
            }

            when (val selection = ShopifyProductVideoSelector.select(videos, limits)) {
                is ShopifyProductVideoSelector.Selection.Rejected -> counter.add(selection.reason.toOutcome())
                is ShopifyProductVideoSelector.Selection.Selected -> {
                    counter.add(VideoImportOutcome.VIDEO_SELECTED)
                    importVideo(candidate, selection.video, importBatchId, counter)
                }
            }
        }
    }

    private fun importVideo(
        candidate: VideoImportCandidate,
        video: ShopifyProductVideoSelector.SelectedVideo,
        importBatchId: String,
        counter: VideoImportOutcomeCounter,
    ) {
        try {
            brandFaireInternalClient.importProductVideo(
                ImportProductVideoRequest(
                    productToken = candidate.productToken.toString(),
                    brandToken = candidate.brandToken.toString(),
                    shopifyMediaId = video.shopifyMediaId,
                    sourceUrl = video.sourceUrl,
                    fileSize = video.fileSizeBytes,
                    importBatchId = importBatchId,
                ),
            )
            counter.add(VideoImportOutcome.IMPORTED_OR_EXISTING)
        } catch (e: ApiFailureException) {
            when (e.failure.reason) {
                ApiFailureReason.CONFLICT -> counter.add(VideoImportOutcome.ALREADY_COVERED)
                ApiFailureReason.NOT_FOUND -> counter.add(VideoImportOutcome.PRODUCT_NOT_ELIGIBLE)
                ApiFailureReason.UNAUTHORIZED, ApiFailureReason.INSUFFICIENT_PERMISSION -> throw e
                ApiFailureReason.BAD_REQUEST, ApiFailureReason.UNPROCESSABLE_ENTITY -> {
                    counter.add(VideoImportOutcome.IMPORT_REJECTED)
                    logImportFailure(candidate, e)
                }

                ApiFailureReason.NETWORK_ERROR,
                ApiFailureReason.INTERNAL_SERVER_ERROR,
                ApiFailureReason.SERVICE_UNAVAILABLE_ERROR,
                ApiFailureReason.GATEWAY_TIMEOUT,
                ApiFailureReason.RATE_LIMITED,
                ApiFailureReason.WEIRD_INTERNAL_ISSUE_RESPONSE,
                ApiFailureReason.TOKEN_REFRESH_RETRYABLE,
                ApiFailureReason.PARSING_ERROR,
                ApiFailureReason.VERSION_MISMATCH,
                ApiFailureReason.UNEXPECTED_RESPONSE,
                ApiFailureReason.UNTRACKED_INVENTORY,
                ApiFailureReason.BUSINESS_LOGIC_OTHER,
                ApiFailureReason.PAYMENT_REQUIRED,
                ApiFailureReason.WEBHOOK_ALREADY_EXISTS,
                ApiFailureReason.PRODUCT_EXISTS_IN_COLLECTION,
                ApiFailureReason.TOKEN_REFRESH_FAILED,
                -> {
                    counter.add(VideoImportOutcome.IMPORT_FAILED)
                    logImportFailure(candidate, e)
                }
            }
        }
    }

    private fun logImportFailure(candidate: VideoImportCandidate, e: ApiFailureException) {
        logger.warn(
            throwable = e,
            message = "Product video import call failed; not retrying",
            metadata = mapOf(
                "productToken" to candidate.productToken,
                "reason" to e.failure.reason,
            ),
        )
    }

    private fun markLinkUnusable(
        linkKey: String,
        posLinkToken: Token<RETAILER_POS_LINK>,
        outcome: VideoImportOutcome,
        candidates: List<VideoImportCandidate>,
        counter: VideoImportOutcomeCounter,
        cause: Exception,
    ) {
        unusableLinkKeys += linkKey
        counter.add(outcome)
        counter.add(VideoImportOutcome.SKIPPED_PRODUCT_AFTER_FETCH_FAILURE, candidates.size)
        logger.warn(
            throwable = cause,
            message = "Shopify link is inactive for video import; skipping its products",
            metadata = mapOf("posLinkToken" to posLinkToken, "skippedProducts" to candidates.size),
        )
    }
}
