package com.faire.homepage

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedRpcProductCachedResultsTest {

    @Test
    fun `serialized field names stay stable for rolling deploys sharing the redis cache`() {
        val fieldNames = HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults::class.java.declaredFields
            .map { it.name }

        assertThat(fieldNames).containsExactlyInAnyOrder(
            "rpcProducts",
            "retrievalAndRankingDebugInfo",
            "requestId",
            "postSlottingCandidateSetId",
        )
    }
}
