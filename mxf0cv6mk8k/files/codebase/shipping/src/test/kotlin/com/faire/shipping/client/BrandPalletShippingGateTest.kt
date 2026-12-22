package com.faire.shipping.client

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.TestGrpcCall
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.client.BrandPalletShippingGate.Ineligibility
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcRequest
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.io.IOException

private val MISSING_FROM_RESPONSE_BRAND_TOKEN = Token.generate<BRAND>()

@TagProductArea(ProductArea.SHIPPING)
internal class BrandPalletShippingGateTest {
    private val shippingRPCServiceApisClient = mockk<ShippingRPCServiceApisClient>()
    private val gate = BrandPalletShippingGate(shippingRPCServiceApisClient)
    private val eligibleBrandToken = Token.generate<BRAND>()
    private val requests = mutableListOf<GetPalletShippingBrandEligibilityRpcRequest>()

    @BeforeEach
    fun setUp() {
        stubBrandEligibility { request ->
            GetPalletShippingBrandEligibilityRpcResponse(
                eligibleByBrandToken = request.brandTokens
                    .filter { it != MISSING_FROM_RESPONSE_BRAND_TOKEN.id }
                    .associateWith { it.toToken<BRAND>() == eligibleBrandToken },
            )
        }
    }

    @Test
    fun `ineligibility is null for an eligible brand shipping within the US`() {
        assertThat(gate.ineligibility(eligibleBrandToken, shipFrom = Country.USA, shipTo = Country.USA)).isNull()
        assertThat(requests.map { it.brandTokens }).containsExactly(listOf(eligibleBrandToken.id))
    }

    @Test
    fun `ineligibility is BRAND_NOT_ENABLED for a brand the RPC marks not eligible`() {
        assertThat(gate.ineligibility(Token.generate<BRAND>(), shipFrom = Country.USA, shipTo = Country.USA))
            .isEqualTo(Ineligibility.BRAND_NOT_ENABLED)
    }

    @Test
    fun `ineligibility is BRAND_NOT_ENABLED for a brand missing from the RPC response`() {
        assertThat(gate.ineligibility(MISSING_FROM_RESPONSE_BRAND_TOKEN, shipFrom = Country.USA, shipTo = Country.USA))
            .isEqualTo(Ineligibility.BRAND_NOT_ENABLED)
    }

    @Test
    fun `ineligibility is BRAND_ELIGIBILITY_UNAVAILABLE when the RPC fails on a supported route`() {
        stubBrandEligibility { throw IOException("timeout") }

        assertThat(gate.ineligibility(eligibleBrandToken, shipFrom = Country.USA, shipTo = Country.USA))
            .isEqualTo(Ineligibility.BRAND_ELIGIBILITY_UNAVAILABLE)
    }

    @ParameterizedTest(name = "{0} to {1}")
    @MethodSource("nonDomesticRoutes")
    fun `ineligibility is ROUTE_NOT_SUPPORTED without an RPC for any brand unless the order ships within the US`(
        shipFrom: Country?,
        shipTo: Country?,
    ) {
        assertThat(gate.ineligibility(eligibleBrandToken, shipFrom = shipFrom, shipTo = shipTo))
            .isEqualTo(Ineligibility.ROUTE_NOT_SUPPORTED)
        assertThat(gate.ineligibility(Token.generate<BRAND>(), shipFrom = shipFrom, shipTo = shipTo))
            .isEqualTo(Ineligibility.ROUTE_NOT_SUPPORTED)
        assertThat(requests).isEmpty()
    }

    @Test
    fun `eligibleBrandTokens returns the brands the RPC marks eligible from one batched call`() {
        val ineligibleBrandToken = Token.generate<BRAND>()

        assertThat(gate.eligibleBrandTokens(setOf(eligibleBrandToken, ineligibleBrandToken)))
            .containsExactly(eligibleBrandToken)
        assertThat(requests.single().brandTokens)
            .containsExactlyInAnyOrder(eligibleBrandToken.id, ineligibleBrandToken.id)
    }

    @Test
    fun `eligibleBrandTokens returns no brands when the RPC fails`() {
        stubBrandEligibility { throw IOException("timeout") }

        assertThat(gate.eligibleBrandTokens(setOf(eligibleBrandToken))).isEmpty()
    }

    @Test
    fun `eligibleBrandTokens skips the RPC for no brands`() {
        assertThat(gate.eligibleBrandTokens(setOf())).isEmpty()
        assertThat(requests).isEmpty()
    }

    private fun stubBrandEligibility(
        respond: (GetPalletShippingBrandEligibilityRpcRequest) -> GetPalletShippingBrandEligibilityRpcResponse,
    ) {
        every { shippingRPCServiceApisClient.GetPalletShippingBrandEligibility() } answers {
            TestGrpcCall.makeGrpcCall { request ->
                requests.add(request)
                respond(request)
            }
        }
    }

    companion object {
        @JvmStatic
        fun nonDomesticRoutes(): List<Arguments> = listOf(
            Arguments.of(Country.USA, Country.CAN),
            Arguments.of(Country.CAN, Country.USA),
            Arguments.of(null, Country.USA),
        )
    }
}
