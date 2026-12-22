package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh.UpdateScope as ProtoUpdateScope

private const val EVENT_MILLIS = 1_700_000_000_000L
private const val PROTO_UNKNOWN_SCOPE_NAME = "UPDATE_SCOPE_UNKNOWN"
private const val UPDATE_SCOPE_VARINT_TAG: Byte = 0x18
private const val UNRECOGNIZED_SCOPE_NUMBER: Byte = 99

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexUpdateRequestTest {
    @Test
    fun `every update scope round trips through its refresh form`() {
        val productToken = Token.generate<PRODUCT>()

        UpdateScope.entries.forEach { scope ->
            val request = IndexUpdateRequest.of(productToken, EVENT_MILLIS, scope)

            val refresh = request.toBrandProductSearchIndexRefresh()

            assertThat(refresh.productToken).isEqualTo(productToken.id)
            assertThat(refresh.eventTimestampMillis).isEqualTo(EVENT_MILLIS)
            assertThat(refresh.updateScope).isEqualTo(scope.toProto())
            assertThat(IndexUpdateRequest.fromBrandProductSearchIndexRefresh(refresh)).isEqualTo(request)
        }
    }

    @Test
    fun `a multi-scope request has no single refresh form`() {
        val request = IndexUpdateRequest.of(
            Token.generate<PRODUCT>(),
            EVENT_MILLIS,
            UpdateScope.CORE_DATA,
            UpdateScope.PRODUCT_TAGS,
        )

        assertThatThrownBy { request.toBrandProductSearchIndexRefresh() }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `an unknown scope decodes to a full re-index`() {
        val productToken = Token.generate<PRODUCT>()
        val refresh = BrandProductSearchIndexRefresh(
            productToken = productToken.id,
            eventTimestampMillis = EVENT_MILLIS,
            updateScope = ProtoUpdateScope.UPDATE_SCOPE_UNKNOWN,
        )

        assertThat(IndexUpdateRequest.fromBrandProductSearchIndexRefresh(refresh))
            .isEqualTo(IndexUpdateRequest.of(productToken, EVENT_MILLIS, UpdateScope.FULL))
    }

    @Test
    fun `a missing scope decodes to a full re-index`() {
        val productToken = Token.generate<PRODUCT>()
        val refresh = BrandProductSearchIndexRefresh(
            productToken = productToken.id,
            eventTimestampMillis = EVENT_MILLIS,
            updateScope = null,
        )

        assertThat(IndexUpdateRequest.fromBrandProductSearchIndexRefresh(refresh))
            .isEqualTo(IndexUpdateRequest.of(productToken, EVENT_MILLIS, UpdateScope.FULL))
    }

    @Test
    fun `a scope value this binary does not know decodes to a full re-index`() {
        val productToken = Token.generate<PRODUCT>()
        val knownFields = BrandProductSearchIndexRefresh(
            productToken = productToken.id,
            eventTimestampMillis = EVENT_MILLIS,
        ).encode()
        val unrecognizedScopeField = byteArrayOf(UPDATE_SCOPE_VARINT_TAG, UNRECOGNIZED_SCOPE_NUMBER)

        val refresh = BrandProductSearchIndexRefresh.ADAPTER.decode(knownFields + unrecognizedScopeField)

        assertThat(refresh.updateScope).isNull()
        assertThat(IndexUpdateRequest.fromBrandProductSearchIndexRefresh(refresh))
            .isEqualTo(IndexUpdateRequest.of(productToken, EVENT_MILLIS, UpdateScope.FULL))
    }

    @Test
    fun `a missing product token is rejected`() {
        val refresh = BrandProductSearchIndexRefresh(
            productToken = null,
            eventTimestampMillis = EVENT_MILLIS,
            updateScope = ProtoUpdateScope.FULL,
        )

        assertThatThrownBy { IndexUpdateRequest.fromBrandProductSearchIndexRefresh(refresh) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `proto scopes mirror the domain update scopes by name`() {
        val domainNames = UpdateScope.entries.mapToSet { it.name }
        val protoNames = ProtoUpdateScope.entries.mapToSet { it.name } - PROTO_UNKNOWN_SCOPE_NAME

        assertThat(protoNames).isEqualTo(domainNames)
    }
}
