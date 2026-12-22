package com.faire.search

import com.faire.events.RequestDataClass
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType

/**
 * Request-level context logged to `impression_requests.request` for mission search pages.
 *
 * Parallel to [com.faire.search.QueryProductsRequestData] for regular search. Mission search fans
 * out to N parallel search service calls (one per sub-query), so there is no single
 * QueryProductsRequest to log; this class captures the mission-level context that is shared across
 * all fan-out branches.
 */
data class MissionImpressionRequest(
    /**
     * Mission-level identifier shared across all sub-queries on a single mission page load.
     *
     * Equal to the request's `rootDataFetchId`; serialized into the JSON `request` blob so analytics
     * queries reading the payload can group sub-query rows without joining to the column.
     */
    val missionRequestId: String,
    val missionToken: String,
    val missionSummary: String,
    /** Sub-query terms the mission fans out into. */
    val queries: List<String>,
    /** User-applied filter keys, uniform across all fan-out branches. */
    val filterKeys: List<String> = listOf(),
    /**
     * Logged using the same per-platform convention as standard search
     * ([com.faire.search.QueryProductsRequestData.pageNumber], set by
     * [com.faire.search.producers.QueryProductsRequestProducer]): logged-in web logs 0-based
     * (page 1 -> 0), mobile app logs 1-based. This lets mission rows flow through the same CPI
     * position normalization (`position_update.sql`) as standard search — which adds 1 to web
     * SEARCH page numbers and maps mobile app page 1 (null/0) -> 1 — resolving to the correct
     * 1-based `page_number` without special-casing the mission surface. The caller sets this
     * convention; the mission search RPC remains 1-based internally.
     */
    val pageNumber: Long,
    /**
     * Matches standard search's convention for the same request: false for logged-in web (0-based
     * [pageNumber]), true otherwise. See [pageNumber].
     */
    val isOneBasedPageNumber: Boolean = false,
    val pageSize: Int,
    val inputType: SearchInputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
    /**
     * Mission search always originates from a mission surface, so this is always
     * [SearchRequestReferrerType.SUGGESTIONS_MISSION].
     */
    val referrer: SearchRequestReferrer = SearchRequestReferrer(
        referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
    ),
) : RequestDataClass
