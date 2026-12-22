package com.faire.brand_page_search_suggestions.producers

import com.faire.api.common.toApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.search.BrandPageSearchSuggestionsClient
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageSearchSuggestionsProducer @Inject constructor(
    private val brandPageSearchSuggestionsClient: BrandPageSearchSuggestionsClient,
) : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        @Query query: String,
    ): GetBrandPageSearchSuggestionsSduiResponse {
        return try {
            brandPageSearchSuggestionsClient.getSuggestions(
                brandToken = brandToken.id,
                query = query,
            )
        } catch (e: GrpcException) {
            if (e.grpcStatus == GrpcStatus.INVALID_ARGUMENT ||
                e.grpcStatus == GrpcStatus.PERMISSION_DENIED
            ) {
                throw e.toApiException()
            }
            GetBrandPageSearchSuggestionsSduiResponse()
        }
    }
}
