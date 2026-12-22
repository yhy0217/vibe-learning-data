package com.faire.product

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductsResponse
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import com.google.common.hash.Hashing
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import kotlin.reflect.full.primaryConstructor

@TagProductArea(ProductArea.PRODUCTS)
internal class ChangedProductResponseTest {
    @get:Rule
    val tagRule = ProductAreaTestSpanTagRule()
    @Test
    fun `product fetch API has been updated`() {
        val productResponseParameters = ProductsResponse::class.primaryConstructor!!.parameters.map { it.name }
            .joinToString(",")
        val hash = Hashing.sha256().hashBytes(productResponseParameters.toByteArray()).toString()
        val expectedHash = "5704faabd78b4fdbb08bdad4b4e48a4e499170f92aaaa602960c353f8ffbf729"

        assertThat(hash)
            .describedAs(
                "Ensure that all fields added to the ProductsResponse proto have an equivalent in ProductApiV2.",
            )
            .withFailMessage(
                "A change was made to the ProductsResponse proto. All fields used for retailer-facing " +
                    "behaviour must also be added to the ProductPageResponse as well and populated " +
                    "using the PdpResponseTransformer. After updating both protos, update this hash. Reach out to " +
                    "#pod-discovery-search-experience with questions.\n\nThe new hash is: $hash",
            )
            .isEqualTo(expectedHash)
    }
}
