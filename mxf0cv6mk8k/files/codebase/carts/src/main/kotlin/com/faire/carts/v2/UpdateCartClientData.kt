package com.faire.carts.v2

import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.Surface
import com.faire.proto.logging.SurfaceVariant

internal data class UpdateCartClientData(
    /**
     * The surface (e.g. homepage, brand page, search page) from which any client-initiated cart change was initiated. Should only be null
     * if the cart change was not initiated by a client action (e.g. by async job).
     */
    val surface: Surface?,
    /**
     * Identifies specific variants of the surface where the event was recorded. E.g. category string such as "apparel" for a category page,
     * brand token for a brand page, etc.
     */
    val surfaceVariant: SurfaceVariant?,
    /**
     * The container (e.g. carousel, search grid) from which any client-initiated cart change was initiated. Should only be null if
     * the cart change was not initiated by a client action (e.g. by async job).
     */
    val productContainerDefinition: ProductContainerDefinition?,
    /**
     * ID that groups all events from a single instance of a client surface (i.e. page) view. Should only be null if the cart change was not
     * initiated by a client action (e.g. by async job).
     */
    val surfaceViewId: String?,
    /**
     *  IDs of all data fetch requests that populated the product component that the cart update was initiated from. Should only be null if
     *  the cart change was not initiated by a client action (e.g. by async job).
     */
    val dataFetchIds: List<String>,
    /**
     * Per-fetch, per-product identifier for the component that the cart update was initiated from. Should only be null if the cart change
     * was not initiated by a client action (e.g. by async job).
     */
    val dataFetchCandidateId: String?,
)
