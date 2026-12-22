package com.faire.shipping.pallet_shipping.endpoint.brand_eligibility

import com.faire.api.isGrpcInvalidArgument
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.http.InternalServicesUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.proto.shipping.PalletBrandEligibilitySourceEnum.PalletBrandEligibilitySource
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.PALLET_BRAND_ELIGIBILITY_SOURCE
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.DbPalletShippingBrandEligibility
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcRequest
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcResponse
import com.faire.shipping.proto.GrpcShippingRPCServiceApisClient
import com.squareup.wire.GrpcClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import okhttp3.OkHttpClient
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val MAX_BRAND_TOKENS = 100
private const val BACKEND_LINKERD_IDENTITY = "backend.default.serviceaccount.identity.linkerd.cluster.local"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetPalletShippingBrandEligibilityRPCActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestShippingAppModule())
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var action: GetPalletShippingBrandEligibilityRPCAction

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var jettyService: JettyService

    @Test
    fun `returns an answer for every requested brand`() {
        val eligibleBrandToken = Token.generate<BRAND>()
        val brandTokenWithoutRow = Token.generate<BRAND>()
        settingsMutator.writeSingleValue(PALLET_BRAND_ELIGIBILITY_SOURCE, PalletBrandEligibilitySource.TABLE)
        transactor.callPrimary { session ->
            DbPalletShippingBrandEligibility.Factory.create(
                session = session,
                brandToken = eligibleBrandToken,
                isEligibleFromDag = true,
                adminOverride = null,
            )
        }

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            action.GetPalletShippingBrandEligibility(
                GetPalletShippingBrandEligibilityRpcRequest(
                    brandTokens = listOf(eligibleBrandToken.id, brandTokenWithoutRow.id),
                ),
            )
        }

        assertThat(response.eligibleByBrandToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(eligibleBrandToken.id to true, brandTokenWithoutRow.id to false),
        )
    }

    @Test
    fun `accepts the maximum number of brand tokens over the wire`() {
        val response = getPalletShippingBrandEligibilityOverTheWire(brandTokenCount = MAX_BRAND_TOKENS)

        assertThat(response.eligibleByBrandToken).hasSize(MAX_BRAND_TOKENS)
    }

    @Test
    fun `rejects more than the maximum number of brand tokens over the wire`() {
        assertThatThrownBy { getPalletShippingBrandEligibilityOverTheWire(brandTokenCount = MAX_BRAND_TOKENS + 1) }
            .isGrpcInvalidArgument(
                "Validation failed: GetPalletShippingBrandEligibilityRpcRequest - brandTokens: " +
                    "Field must be at most 100 characters",
            )
    }

    private fun getPalletShippingBrandEligibilityOverTheWire(
        brandTokenCount: Int,
    ): GetPalletShippingBrandEligibilityRpcResponse {
        val client = GrpcShippingRPCServiceApisClient(
            GrpcClient.Builder()
                .client(OkHttpClient())
                .baseUrl(jettyService.httpServerUrl)
                .build(),
        )
        val call = client.GetPalletShippingBrandEligibility()
        call.requestMetadata = mapOf(InternalServicesUtils.SERVICE_HEADER to BACKEND_LINKERD_IDENTITY)
        return call.executeBlocking(
            GetPalletShippingBrandEligibilityRpcRequest(
                brandTokens = List(brandTokenCount) { Token.generate<BRAND>().id },
            ),
        )
    }
}
