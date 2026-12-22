package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.SecretString
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient.Companion.PAGE_SIZE_DEFAULT
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ACCESS_TOKEN = "access-token"
private const val PAGE = 3
private val VENDOR_STATUSES = listOf("Awaiting", "Processing")
private val EXTERNAL_IDS = listOf("wro_1", "wro_2")

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentPageListerUnitTest {
    private val fulfillmentAuthenticationService = mockk<FulfillmentAuthenticationService>()
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val pageLister = FulfillmentInboundShipmentPageLister(
        fulfillmentAuthenticationService = fulfillmentAuthenticationService,
        fulfillmentVendorClient = fulfillmentVendorClient,
    )
    private val brandToken = Token.generate<BRAND>()
    private val accessTokenVendors = mutableListOf<FulfillmentVendor>()
    private val requestedPageSizes = mutableListOf<Int>()
    private val requestedVendorStatuses = mutableListOf<List<String>?>()
    private val requestedExternalIds = mutableListOf<List<String>?>()

    @BeforeEach
    fun setUp() {
        every {
            fulfillmentAuthenticationService.getAccessToken(any(), any())
        } answers {
            accessTokenVendors += secondArg<FulfillmentVendor>()
            SecretString(ACCESS_TOKEN)
        }
        every {
            fulfillmentVendorClient.listInboundShipments(any(), any(), any(), any(), any(), any())
        } answers {
            requestedPageSizes += thirdArg<Int>()
            requestedExternalIds += arg<List<String>?>(3)
            requestedVendorStatuses += arg<List<String>?>(4)
            FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipmentListPage(
                inboundShipments = listOf(),
                page = secondArg<Int>(),
                pageSize = thirdArg<Int>(),
            )
        }
    }

    @Test
    fun `lists the requested page for the brand`() {
        val result = pageLister.listPageOrNull(brandToken = brandToken, page = PAGE)

        with(result!!) {
            assertThat(page).isEqualTo(PAGE)
            assertThat(pageSize).isEqualTo(PAGE_SIZE_DEFAULT)
        }
        assertThat(requestedPageSizes.single()).isEqualTo(PAGE_SIZE_DEFAULT)
        assertThat(accessTokenVendors.single()).isEqualTo(FulfillmentVendor.SHIPBOB)
    }

    @Test
    fun `forwards the vendor status filter to the vendor list`() {
        pageLister.listPageOrNull(brandToken = brandToken, page = PAGE, vendorStatuses = VENDOR_STATUSES)

        assertThat(requestedVendorStatuses.single()).isEqualTo(VENDOR_STATUSES)
    }

    @Test
    fun `forwards the external id filter to the vendor list`() {
        pageLister.listPageOrNull(brandToken = brandToken, page = PAGE, vendorIds = EXTERNAL_IDS)

        assertThat(requestedExternalIds.single()).isEqualTo(EXTERNAL_IDS)
    }

    @Test
    fun `returns null without listing when the brand has no valid auth`() {
        every {
            fulfillmentAuthenticationService.getAccessToken(any(), any())
        } returns null

        val result = pageLister.listPageOrNull(brandToken = brandToken, page = PAGE)

        assertThat(result).isNull()
        assertThat(requestedPageSizes).isEmpty()
    }
}
