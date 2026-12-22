package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SortOrder
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.proto.shipping.ListInboundShipmentsRequest
import com.faire.proto.shipping.ListInboundShipmentsRequest.SortBy
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListFilter
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListSort
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListSort.Column
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentSearchTerms
import com.faire.yawn.pagination.PageNumber
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val EXTERNAL_ID = "1013166"
private val BRAND_TOKEN = Token.generate<BRAND>()
private val CREATED_FROM = DateTime(2026, 11, 1, 0, 0)
private val CREATED_TO = DateTime(2026, 11, 2, 0, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class InboundShipmentListRequestConverterTest {
    @Test
    fun `toFilter maps statuses and the created range for the brand`() {
        val request = ListInboundShipmentsRequest(
            statuses = listOf(Status.DRAFT, Status.FAILED),
            createdFrom = CREATED_FROM.millis,
            createdTo = CREATED_TO.millis,
        )

        assertThat(InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, request)).isEqualTo(
            FulfillmentInboundShipmentListFilter(
                brandToken = BRAND_TOKEN,
                statuses = setOf(Status.DRAFT, Status.FAILED),
                createdAtOrAfter = CREATED_FROM,
                createdBefore = CREATED_TO,
                search = null,
            ),
        )
    }

    @Test
    fun `toFilter treats a missing, empty or blank query as no search`() {
        assertThat(search(null)).isNull()
        assertThat(search("")).isNull()
        assertThat(search("   ")).isNull()
    }

    @Test
    fun `toFilter matches nothing for text that is neither an external id nor a token`() {
        assertThat(search("  Spring restock ")).isEqualTo(
            FulfillmentInboundShipmentSearchTerms(vendorId = null, inboundShipmentToken = null),
        )
    }

    @Test
    fun `toFilter finds an external id with or without a WRO or hash prefix`() {
        listOf(" 1013166 ", "#1013166", "WRO 1013166", "WRO #1013166", "WRO-1013166", "wro1013166").forEach { query ->
            assertThat(search(query)!!.vendorId).describedAs(query).isEqualTo(EXTERNAL_ID)
        }
    }

    @Test
    fun `toFilter does not treat a prefix without digits or with other characters as an external id`() {
        listOf("WRO-", "#", "PO-1013166", "1013166a").forEach { query ->
            assertThat(search(query)!!.vendorId).describedAs(query).isNull()
        }
    }

    @Test
    fun `toFilter finds an inbound shipment token as shown on screen or in full`() {
        val token = Token.generate<FULFILLMENT_INBOUND_SHIPMENT>()
        val displayToken = token.withoutPrefix().uppercase()

        listOf(displayToken, "#$displayToken", token.id, token.id.uppercase()).forEach { query ->
            assertThat(search(query)!!.inboundShipmentToken).describedAs(query).isEqualTo(token)
        }
    }

    @Test
    fun `toFilter does not treat another token type as an inbound shipment token`() {
        assertThat(search(BRAND_TOKEN.id)!!.inboundShipmentToken).isNull()
    }

    @Test
    fun `toFilter drops the unknown status and treats no known status as every status`() {
        val mixed = ListInboundShipmentsRequest(
            statuses = listOf(Status.DRAFT, Status.STATUS_UNKNOWN),
        )
        val onlyUnknown = ListInboundShipmentsRequest(statuses = listOf(Status.STATUS_UNKNOWN))

        assertThat(InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, mixed).statuses).containsExactly(Status.DRAFT)
        assertThat(InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, onlyUnknown).statuses).isNull()
        assertThat(InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, ListInboundShipmentsRequest()).statuses)
            .isNull()
    }

    @Test
    fun `toFilter accepts a range with only a start or only an end`() {
        with(InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, ListInboundShipmentsRequest(createdFrom = CREATED_FROM.millis))) {
            assertThat(createdAtOrAfter).isEqualTo(CREATED_FROM)
            assertThat(createdBefore).isNull()
        }
        with(InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, ListInboundShipmentsRequest(createdTo = CREATED_TO.millis))) {
            assertThat(createdAtOrAfter).isNull()
            assertThat(createdBefore).isEqualTo(CREATED_TO)
        }
    }

    @Test
    fun `toFilter accepts a range that starts and ends together and rejects one that starts after it ends`() {
        val sameMoment = ListInboundShipmentsRequest(createdFrom = CREATED_FROM.millis, createdTo = CREATED_FROM.millis)
        val backwards = ListInboundShipmentsRequest(createdFrom = CREATED_TO.millis, createdTo = CREATED_FROM.millis)

        assertThat(InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, sameMoment).createdBefore).isEqualTo(CREATED_FROM)
        assertThatThrownBy { InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, backwards) }
            .isBadRequest("createdFrom must not be after createdTo")
    }

    @Test
    fun `toSort defaults to newest created first`() {
        assertThat(InboundShipmentListRequestConverter.toSort(ListInboundShipmentsRequest())).isEqualTo(
            FulfillmentInboundShipmentListSort(column = Column.CREATED_AT, descending = true),
        )
    }

    @Test
    fun `toSort maps expected arrival and ascending order`() {
        val request = ListInboundShipmentsRequest(sortBy = SortBy.EXPECTED_ARRIVAL, sortOrder = SortOrder.ASC)

        assertThat(InboundShipmentListRequestConverter.toSort(request)).isEqualTo(
            FulfillmentInboundShipmentListSort(column = Column.EXPECTED_ARRIVAL_DATE, descending = false),
        )
    }

    @Test
    fun `toPage defaults to the first page of 50`() {
        assertThat(InboundShipmentListRequestConverter.toPage(ListInboundShipmentsRequest()))
            .isEqualTo(PageNumber.oneIndexed(1) / 50)
    }

    @Test
    fun `toPage keeps the requested page and caps the page size at 100`() {
        val request = ListInboundShipmentsRequest(paginationData = RequestPaginationData(pageNumber = 3, pageSize = 500))

        assertThat(InboundShipmentListRequestConverter.toPage(request)).isEqualTo(PageNumber.oneIndexed(3) / 100)
    }

    private fun search(query: String?): FulfillmentInboundShipmentSearchTerms? =
        InboundShipmentListRequestConverter.toFilter(BRAND_TOKEN, ListInboundShipmentsRequest(query = query)).search
}
