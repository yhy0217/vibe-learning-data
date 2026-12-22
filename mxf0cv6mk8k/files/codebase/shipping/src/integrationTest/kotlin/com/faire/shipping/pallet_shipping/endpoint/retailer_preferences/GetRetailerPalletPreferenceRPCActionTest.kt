package com.faire.shipping.pallet_shipping.endpoint.retailer_preferences

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.proto.data.RetailerPalletPreference
import com.faire.proto.data.RetailerPalletPreference.DECLINED
import com.faire.proto.data.RetailerPalletPreference.UNCONFIRMED
import com.faire.shipping.pallet_shipping.persistence.retailer_preferences.DbRetailerAddressPalletPreference
import com.faire.shipping.proto.GetRetailerPalletPreferenceRpcRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/** Runs against CockroachDB only: `retailer_address_pallet_preferences` lives only in shipping's CockroachDB store. */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetRetailerPalletPreferenceRPCActionTest {
    @MiskTestModule
    private val module = RetailerPalletPreferencesTestModule()

    @Inject
    private lateinit var action: GetRetailerPalletPreferenceRPCAction

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `returns the saved preference and UNCONFIRMED when none is saved`() {
        val savedAddressToken = Token.generate<ADDRESS>()
        val unsavedAddressToken = Token.generate<ADDRESS>()
        transactor.callPrimary { session ->
            DbRetailerAddressPalletPreference.Factory.create(
                session = session,
                retailerToken = Token.generate<RETAILER>(),
                addressToken = savedAddressToken,
                palletPreference = DECLINED,
                updatedByUserToken = null,
            )
        }

        assertThat(getRetailerPalletPreference(savedAddressToken.id)).isEqualTo(DECLINED)
        assertThat(getRetailerPalletPreference(unsavedAddressToken.id)).isEqualTo(UNCONFIRMED)
    }

    @Test
    fun `requires an address token`() {
        assertThatThrownBy { getRetailerPalletPreference(null) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("addressToken is required")
    }

    private fun getRetailerPalletPreference(addressToken: String?): RetailerPalletPreference? =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.GetRetailerPalletPreference(GetRetailerPalletPreferenceRpcRequest(addressToken = addressToken))
        }.preference
}
