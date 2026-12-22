package com.faire.shipping.pallet_shipping.endpoint.retailer_preferences

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.RetailerPalletPreference
import com.faire.proto.data.RetailerPalletPreference.ACCEPTED
import com.faire.proto.data.RetailerPalletPreference.DECLINED
import com.faire.proto.data.RetailerPalletPreference.UNCONFIRMED
import com.faire.proto.shipping.RetailerAddressPalletPreference
import com.faire.proto.shipping.RetailerAddressPalletPreferenceList
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_PALLET_SHIPPING_SOYO_RETAILER_260921
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.pallet_shipping.persistence.retailer_preferences.DbRetailerAddressPalletPreference
import com.faire.shipping.pallet_shipping.persistence.retailer_preferences.DbRetailerAddressPalletPreferenceTable
import com.faire.shipping.pallet_shipping.service.retailer_preferences.RetailerAddressPalletPreferenceRequestValidator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Runs against CockroachDB only: both `retailer_address_pallet_preferences` and the replicated `addresses`
 * table this action checks ownership against live only in shipping's CockroachDB store.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RetailerPalletPreferencesActionTest {
    @MiskTestModule
    private val module = RetailerPalletPreferencesTestModule()

    @Inject
    private lateinit var action: RetailerPalletPreferencesAction

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var userSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var userToken: Token<USER>

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        userToken = userSessionTestFixture.setUpRetailerUserSession(retailerToken)
    }

    @Test
    fun `get returns UNCONFIRMED for every active address without a saved preference`() {
        val addressToken = seedAddress()

        val preferences = getPalletPreferences().preferences

        assertThat(preferences.map { it.addressToken }).containsExactly(addressToken.id)
        assertThat(preferences.map { it.preference }).containsOnly(UNCONFIRMED)
    }

    @Test
    fun `post saves ACCEPTED or DECLINED per address and get returns the saved preference`() {
        val acceptedAddressToken = seedAddress()
        val declinedAddressToken = seedAddress()

        val response = updatePalletPreferences(
            palletPreferences(acceptedAddressToken to ACCEPTED, declinedAddressToken to DECLINED),
        )

        assertThat(response.preferenceFor(acceptedAddressToken)).isEqualTo(ACCEPTED)
        assertThat(response.preferenceFor(declinedAddressToken)).isEqualTo(DECLINED)
        with(getPalletPreferences()) {
            assertThat(preferenceFor(acceptedAddressToken)).isEqualTo(ACCEPTED)
            assertThat(preferenceFor(declinedAddressToken)).isEqualTo(DECLINED)
        }

        updatePalletPreferences(palletPreferences(acceptedAddressToken to DECLINED))

        assertThat(getPalletPreferences().preferenceFor(acceptedAddressToken)).isEqualTo(DECLINED)
        assertThat(savedPreferencesByAddressToken()).isEqualTo(
            mapOf(acceptedAddressToken to DECLINED, declinedAddressToken to DECLINED),
        )
    }

    @Test
    fun `post records the session user on every saved and updated row`() {
        val addressToken = seedAddress()

        updatePalletPreferences(palletPreferences(addressToken to ACCEPTED))
        assertThat(savedUpdatedByUserToken()).isEqualTo(userToken)

        val otherUserToken = userSessionTestFixture.setUpRetailerUserSession(retailerToken)
        updatePalletPreferences(palletPreferences(addressToken to DECLINED))
        assertThat(savedUpdatedByUserToken()).isEqualTo(otherUserToken)
    }

    @Test
    fun `get lists at most MAX_PREFERENCES addresses ordered by token`() {
        val maxPreferences = RetailerAddressPalletPreferenceRequestValidator.MAX_PREFERENCES
        val addressTokens = (1..maxPreferences + 1).map { seedAddress() }.sortedBy { it.id }
        updatePalletPreferences(palletPreferences(addressTokens.first() to ACCEPTED))

        val listed = getPalletPreferences().preferences

        assertThat(listed.map { it.addressToken }).containsExactlyElementsOf(
            addressTokens.take(maxPreferences).map { it.id },
        )
        assertThat(listed.first().preference).isEqualTo(ACCEPTED)
    }

    @Test
    fun `post rejects an address that belongs to another retailer`() {
        val otherRetailerAddressToken = shippingAddressSeeder.create(retailerToken = Token.generate())
        val ownAddressToken = seedAddress()

        assertThatThrownBy {
            updatePalletPreferences(
                palletPreferences(ownAddressToken to ACCEPTED, otherRetailerAddressToken to ACCEPTED),
            )
        }.isNotFound()

        assertThat(savedPreferencesByAddressToken()).isEmpty()
        assertThat(getPalletPreferences().preferenceFor(ownAddressToken)).isEqualTo(UNCONFIRMED)
    }

    @Test
    fun `post rejects an address with no owning retailer and get does not list it`() {
        val unownedAddressToken = shippingAddressSeeder.create()

        assertThatThrownBy {
            updatePalletPreferences(palletPreferences(unownedAddressToken to ACCEPTED))
        }.isNotFound()

        assertThat(getPalletPreferences().preferences).isEmpty()
    }

    @Test
    fun `post rejects an inactive address and get does not list it`() {
        val addressToken = shippingAddressSeeder.create(retailerToken = retailerToken, active = false)

        assertThatThrownBy {
            updatePalletPreferences(palletPreferences(addressToken to ACCEPTED))
        }.isNotFound()

        assertThat(savedPreferencesByAddressToken()).isEmpty()
        assertThat(getPalletPreferences().preferences).isEmpty()
    }

    @Test
    fun `post with UNCONFIRMED and a promptedOrderToken writes no address row`() {
        val addressToken = seedAddress()

        updatePalletPreferences(
            palletPreferences(addressToken to UNCONFIRMED).copy(promptedOrderToken = Token.generate<ORDER>().id),
        )

        assertThat(savedPreferencesByAddressToken()).isEmpty()
        assertThat(getPalletPreferences().preferenceFor(addressToken)).isEqualTo(UNCONFIRMED)
    }

    @Test
    fun `post with UNCONFIRMED and DECLINED entries only writes the DECLINED address row`() {
        val unconfirmedAddressToken = seedAddress()
        val savedAddressToken = seedAddress()

        updatePalletPreferences(
            palletPreferences(
                unconfirmedAddressToken to UNCONFIRMED,
                savedAddressToken to DECLINED,
            ).copy(promptedOrderToken = Token.generate<ORDER>().id),
        )

        assertThat(savedPreferencesByAddressToken()).isEqualTo(mapOf(savedAddressToken to DECLINED))
    }

    @Test
    fun `post rejects UNCONFIRMED without a promptedOrderToken`() {
        val addressToken = seedAddress()

        assertThatThrownBy {
            updatePalletPreferences(palletPreferences(addressToken to UNCONFIRMED))
        }.isBadRequest()

        assertThat(savedPreferencesByAddressToken()).isEmpty()
    }

    @Test
    fun `endpoints reject a session without a retailer`() {
        val addressToken = seedAddress()
        userSessionTestFixture.setUpBrandUserSession(Token.generate<BRAND>())

        assertThatThrownBy { getPalletPreferences() }.isUnauthorized()
        assertThatThrownBy { updatePalletPreferences(palletPreferences(addressToken to ACCEPTED)) }.isUnauthorized()
        assertThat(savedPreferencesByAddressToken()).isEmpty()
    }

    @Test
    fun `endpoints are hidden when the retailer toggle is off`() {
        val addressToken = seedAddress()
        settingsMutator.writeSingleValue(ENABLE_PALLET_SHIPPING_SOYO_RETAILER_260921, false)

        assertThatThrownBy { getPalletPreferences() }.isNotFound()
        assertThatThrownBy { updatePalletPreferences(palletPreferences(addressToken to ACCEPTED)) }.isNotFound()
        assertThat(savedPreferencesByAddressToken()).isEmpty()
    }

    private fun seedAddress(): Token<ADDRESS> = shippingAddressSeeder.create(retailerToken = retailerToken)

    private fun getPalletPreferences(): RetailerAddressPalletPreferenceList =
        actionScopedRequestInformationProvider.enteringActionScope { action.getPalletPreferences() }

    private fun updatePalletPreferences(
        request: RetailerAddressPalletPreferenceList,
    ): RetailerAddressPalletPreferenceList =
        actionScopedRequestInformationProvider.enteringActionScope { action.updatePalletPreferences(request) }

    private fun palletPreferences(
        vararg entries: Pair<Token<ADDRESS>, RetailerPalletPreference>,
    ): RetailerAddressPalletPreferenceList {
        return RetailerAddressPalletPreferenceList(
            preferences = entries.map { (addressToken, preference) ->
                RetailerAddressPalletPreference(addressToken = addressToken.id, preference = preference)
            },
        )
    }

    private fun RetailerAddressPalletPreferenceList.preferenceFor(addressToken: Token<ADDRESS>): RetailerPalletPreference? {
        return preferences.single { it.addressToken == addressToken.id }.preference
    }

    private fun savedPreferencesByAddressToken(): Map<Token<ADDRESS>, RetailerPalletPreference> {
        return transactor.callPrimaryReadOnly { session ->
            savedRows(session).associate { it.addressToken to it.palletPreference }
        }
    }

    private fun savedUpdatedByUserToken(): Token<USER>? {
        return transactor.callPrimaryReadOnly { session -> savedRows(session).single().updatedByUserToken }
    }

    private fun savedRows(session: ReadSession): List<DbRetailerAddressPalletPreference> {
        return session.createYawnCriteria(DbRetailerAddressPalletPreferenceTable) { preferences ->
            addEq(preferences.retailerToken, retailerToken)
        }.list()
    }
}
