package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.MediaAssetOverride
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_VIDEO
import com.faire.proto.data.Product
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.products.PromotedType
import com.squareup.wire.WireField
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

private const val PROTO_FIELD_COUNT = 6
private const val IMPRESSION_ID = "test-impression-id"
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RpcProductTest {
    @Test
    fun `fromProto captures promoted product metadata`() {
        val product = ProductForEnrichment.fromProto(
            RpcProductProto(
                token = PRODUCT_TOKEN.id,
                isPromoted = true,
                promotedTypeList = PromotedTypeList(promotedTypes = listOf(PromotedType.ADS)),
                productCandidateId = IMPRESSION_ID,
            ),
        )

        with(product) {
            assertThat(token).isEqualTo(PRODUCT_TOKEN)
            assertThat(isPromoted).isTrue()
            assertThat(promotedBy).containsExactly(Product.PromotedType.ADS)
            assertThat(impressionId).isEqualTo(IMPRESSION_ID)
        }
    }

    @Test
    fun `mediaAssetOverride round trips through the proto`() {
        val override = MediaAssetOverride(format = AUTOPLAY_VIDEO)

        val product = ProductForEnrichment.fromProto(
            RpcProductProto(token = PRODUCT_TOKEN.id, mediaAssetOverride = override),
        )

        assertThat(product.mediaAssetOverride).isEqualTo(override)
        assertThat(product.toProto().mediaAssetOverride).isEqualTo(override)
    }

    @Test
    fun `mediaAssetOverride is absent when search sends none`() {
        val product = ProductForEnrichment.fromProto(RpcProductProto(token = PRODUCT_TOKEN.id))

        assertThat(product.mediaAssetOverride).isNull()
        assertThat(product.toProto().mediaAssetOverride).isNull()
    }

    @Test
    fun `proto declares exactly the fields the data class maps`() {
        val wireFields = RpcProductProto::class.java.declaredFields.count { it.isAnnotationPresent(WireField::class.java) }

        assertThat(wireFields).isEqualTo(PROTO_FIELD_COUNT)
    }

    @Test
    fun `round trips every proto field through the data class`() {
        val proto = RpcProductProto(
            token = PRODUCT_TOKEN.id,
            promotedTypeList = PromotedTypeList(promotedTypes = listOf(PromotedType.ADS)),
            productCandidateId = IMPRESSION_ID,
            isPromoted = true,
            mediaAssetOverride = MediaAssetOverride(format = AUTOPLAY_VIDEO),
            originatingDataFetchV2Id = "hop_1",
        )

        val product = ProductForEnrichment.fromProto(proto)

        assertThat(product.originatingDataFetchV2Id).isEqualTo("hop_1")
        assertThat(product.toProto()).isEqualTo(proto)
    }

    @Test
    fun `defaults leave optional fields empty`() {
        val product = ProductForEnrichment(token = PRODUCT_TOKEN)

        assertThat(product.promotedBy).isEmpty()
        assertThat(product.isPromoted).isNull()
        assertThat(product.impressionId).isNull()
        assertThat(product.mediaAssetOverride).isNull()
        assertThat(product.originatingDataFetchV2Id).isNull()
    }
}
