package com.faire.shop_integration.faire

import com.faire.api.ApiException
import com.faire.api.common.toGrpcStatusDetails
import com.faire.api.isUnavailable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.TestGrpcCall
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.proto.CrmServiceClient
import com.faire.crm.proto.GetBrandWidgetInfoRequest
import com.faire.crm.proto.GetBrandWidgetInfoResponse
import com.faire.crm.proto.SetBrandWidgetAddedToSiteRequest
import com.faire.crm.proto.SetBrandWidgetAddedToSiteResponse
import com.faire.localization.LocaleKey
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import com.faire.proto.data.ApiError
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class RealBrandWidgetClientTest {
    private val crmServiceClient = mockk<CrmServiceClient>()
    private val client = RealBrandWidgetClient(crmServiceClient)
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `returns the widget info of the CRM service`() {
        val expectedResponse = GetBrandWidgetInfoResponse(
            brandWidgetToken = "bw_configurable",
            brandName = "Wholesale Brand",
            widgetStatus = ConfigurableWidgetStatus.ADDED_TO_SITE,
        )
        val requests = mutableListOf<GetBrandWidgetInfoRequest>()
        every { crmServiceClient.GetBrandWidgetInfo() } returns TestGrpcCall.makeGrpcCall { request ->
            requests.add(request)
            expectedResponse
        }

        val response = client.getBrandWidgetInfo(brandToken)

        assertThat(response).isEqualTo(expectedResponse)
        assertThat(requests).containsExactly(GetBrandWidgetInfoRequest(brandToken = brandToken.id))
    }

    @Test
    fun `surfaces a not found from the CRM service as a 404 api exception`() {
        val apiError = ApiError(
            statusCode = 404,
            statusType = "Not Found",
            message = "Brand not found",
        )
        every { crmServiceClient.GetBrandWidgetInfo() } returns TestGrpcCall.makeGrpcCall<
            GetBrandWidgetInfoRequest,
            GetBrandWidgetInfoResponse,
            > {
            throw GrpcException(
                grpcStatus = GrpcStatus.NOT_FOUND,
                grpcMessage = "Not found",
                grpcStatusDetails = apiError.toGrpcStatusDetails(),
            )
        }

        assertThatThrownBy { client.getBrandWidgetInfo(brandToken) }
            .isInstanceOfSatisfying(ApiException::class.java) { exception ->
                assertThat(exception.statusCode).isEqualTo(404)
            }
    }

    @Test
    fun `surfaces a failed default page save from the CRM service with its service error code`() {
        val apiError = ApiError(
            statusCode = 503,
            statusType = "Service Unavailable",
            message = "Couldn't save the default wholesale page for brand $brandToken",
            serviceErrorCode = "DEFAULT_PAGE_SAVE_FAILED",
        )
        every { crmServiceClient.SetBrandWidgetAddedToSite() } returns TestGrpcCall.makeGrpcCall<
            SetBrandWidgetAddedToSiteRequest,
            SetBrandWidgetAddedToSiteResponse,
            > {
            throw GrpcException(
                grpcStatus = GrpcStatus.UNAVAILABLE,
                grpcMessage = "Unavailable",
                grpcStatusDetails = apiError.toGrpcStatusDetails(),
            )
        }

        assertThatThrownBy {
            client.setBrandWidgetAddedToSite(
                brandToken = brandToken,
                targetWidgetStatus = ConfigurableWidgetStatus.ADDED_TO_SITE,
                source = SetBrandWidgetAddedToSiteRequest.Source.SHOPIFY_WHOLESALE_STOREFRONT,
                defaultCopyLocaleKey = null,
            )
        }.isUnavailable("Couldn't save the default wholesale page for brand $brandToken").satisfies {
            assertThat((it as ApiException).error.serviceErrorCode).isEqualTo("DEFAULT_PAGE_SAVE_FAILED")
        }
    }

    @Test
    fun `sets the brand widget status through the CRM service`() {
        val expectedResponse = SetBrandWidgetAddedToSiteResponse(
            widgetStatus = ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING,
        )
        val requests = mutableListOf<SetBrandWidgetAddedToSiteRequest>()
        every { crmServiceClient.SetBrandWidgetAddedToSite() } returns TestGrpcCall.makeGrpcCall { request ->
            requests.add(request)
            expectedResponse
        }

        val response = client.setBrandWidgetAddedToSite(
            brandToken = brandToken,
            targetWidgetStatus = ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING,
            source = SetBrandWidgetAddedToSiteRequest.Source.SHOPIFY_WHOLESALE_STOREFRONT,
            defaultCopyLocaleKey = LocaleKey.FRENCH,
        )

        assertThat(response).isEqualTo(expectedResponse)
        assertThat(requests).containsExactly(
            SetBrandWidgetAddedToSiteRequest(
                brandToken = brandToken.id,
                source = SetBrandWidgetAddedToSiteRequest.Source.SHOPIFY_WHOLESALE_STOREFRONT,
                targetWidgetStatus = ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING,
                defaultCopyLocaleKey = LocaleKey.FRENCH.toProto(),
            ),
        )
    }
}
