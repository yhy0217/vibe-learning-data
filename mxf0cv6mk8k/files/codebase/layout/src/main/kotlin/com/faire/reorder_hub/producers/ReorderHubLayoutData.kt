package com.faire.reorder_hub.producers

import com.faire.layout.LeanProductTilesWithBrands
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsResponse

data class ReorderHubLayoutData(
    val response: GetReorderHubPageSDUIFilteredComponentsResponse,
    val leanProductTilesWithBrands: LeanProductTilesWithBrands,
    val postSlottingCandidateSetId: String?,
)
