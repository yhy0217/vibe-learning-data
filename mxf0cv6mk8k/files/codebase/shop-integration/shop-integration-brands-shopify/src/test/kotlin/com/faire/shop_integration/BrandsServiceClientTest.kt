package com.faire.shop_integration

import com.faire.api.LocalGrpcCall
import com.faire.brands.proto.BrandsRPCServiceOnboardingMigratingApisServiceClient
import com.faire.brands.proto.GetBrandInboundApplicationInfoRequest
import com.faire.brands.proto.GetBrandInboundApplicationInfoResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.brand.referrals.BrandInboundApplicationWaitlistedReason
import com.faire.test.throwingProxy
import com.squareup.wire.GrpcCall
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandsServiceClientTest {

    @Test
    fun `returns STATUS_UNKNOWN when gRPC call throws`() {
        val rpcClient = object : BrandsRPCServiceOnboardingMigratingApisServiceClient
        by throwingProxy(message = { "not stubbed" }) {
            override fun GetBrandInboundApplicationInfo():
                GrpcCall<GetBrandInboundApplicationInfoRequest, GetBrandInboundApplicationInfoResponse> {
                return LocalGrpcCall { throw RuntimeException("connection refused") }
            }
        }
        val client = BrandsServiceClient(rpcClient)
        val token: Token<BRAND_INBOUND_APPLICATION> = Token.generate()

        val result = client.getBrandInboundApplicationInfo(token)

        assertThat(result.brandInboundApplicationStatus)
            .isEqualTo(BrandInboundApplicationStatus.BRAND_INBOUND_APPLICATION_STATUS_UNKNOWN)
        assertThat(result.brandInboundApplicationWaitlistedReason).isNull()
        assertThat(result.brandApplicationName).isNull()
    }

    @Test
    fun `maps successful gRPC response to domain type`() {
        val rpcClient = object : BrandsRPCServiceOnboardingMigratingApisServiceClient
        by throwingProxy(message = { "not stubbed" }) {
            override fun GetBrandInboundApplicationInfo():
                GrpcCall<GetBrandInboundApplicationInfoRequest, GetBrandInboundApplicationInfoResponse> {
                return LocalGrpcCall { request ->
                    GetBrandInboundApplicationInfoResponse(
                        status = GetBrandInboundApplicationInfoResponse.Status.REJECTED,
                        waitlistedReason = BrandInboundApplicationWaitlistedReason.REGION_NOT_SUPPORTED,
                        brandName = "Test Brand",
                    )
                }
            }
        }
        val client = BrandsServiceClient(rpcClient)
        val token: Token<BRAND_INBOUND_APPLICATION> = Token.generate()

        val result = client.getBrandInboundApplicationInfo(token)

        assertThat(result.brandInboundApplicationStatus).isEqualTo(BrandInboundApplicationStatus.REJECTED)
        assertThat(result.brandInboundApplicationWaitlistedReason)
            .isEqualTo(BrandInboundApplicationWaitlistedReason.REGION_NOT_SUPPORTED)
        assertThat(result.brandApplicationName).isEqualTo("Test Brand")
    }

    @Test
    fun `maps null status to STATUS_UNKNOWN`() {
        val rpcClient = object : BrandsRPCServiceOnboardingMigratingApisServiceClient
        by throwingProxy(message = { "not stubbed" }) {
            override fun GetBrandInboundApplicationInfo():
                GrpcCall<GetBrandInboundApplicationInfoRequest, GetBrandInboundApplicationInfoResponse> {
                return LocalGrpcCall { GetBrandInboundApplicationInfoResponse() }
            }
        }
        val client = BrandsServiceClient(rpcClient)
        val token: Token<BRAND_INBOUND_APPLICATION> = Token.generate()

        val result = client.getBrandInboundApplicationInfo(token)

        assertThat(result.brandInboundApplicationStatus)
            .isEqualTo(BrandInboundApplicationStatus.BRAND_INBOUND_APPLICATION_STATUS_UNKNOWN)
    }
}
