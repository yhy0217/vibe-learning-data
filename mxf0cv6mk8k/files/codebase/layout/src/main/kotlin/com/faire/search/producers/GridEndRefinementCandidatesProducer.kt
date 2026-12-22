package com.faire.search.producers

import com.faire.proto.data.SearchServiceClient
import com.faire.search.producers.RefinementCardPlacement.GRID_END
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class GridEndRefinementCandidatesProducer @Inject constructor(
    searchServiceClient: SearchServiceClient,
) : RefinementCandidatesProducer(placement = GRID_END, searchServiceClient = searchServiceClient)
