package com.faire.shipping.backfills.ups_dap

import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.easypost.EasyPostCreateUpsDapCarrierAccountRequest
import com.faire.proto.easypost.EasyPostCreateUpsDapCarrierAccountResponse
import com.faire.proto.easypost.EasyPostError
import com.faire.shipments.BrandShippingAddressUpsDapCarrierAccountQueries
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddressTable
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.vendor.easypost.FakeUpsDapGhostAccountEasyPostServiceApi
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val STORED_ADDRESS1 = "1 Test Way Building"
private const val STORED_CITY = "Testville"
private const val STORED_POSTAL_CODE = "00001"
private const val FIXED_STREET1 = "1 TEST WAY"
private const val FIXED_STREET2 = "UNIT 0"
private const val FIXED_CITY = "TESTVILLE"
private const val FIXED_POSTAL_CODE = "00000"
private const val FIXED_PHONE_NUMBER = "5555550100"
private const val ACCOUNT_ID_SUFFIX = "0123456789abcdef"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UpsDapBlacklistFixerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var fixer: UpsDapBlacklistFixer

    @Inject
    private lateinit var upsDapGhostAccountEasyPostServiceApi: FakeUpsDapGhostAccountEasyPostServiceApi

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var dbBlacklistAddressFactory: DbUpsDapCarrierAccountBlackListAddress.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Test
    fun `creates the account with the fixed address on the original token and soft deletes the blacklist row`() {
        val fix = seedBlacklistedAddressFix()

        val outcome = fixer.apply(fix, dryRun = false)

        assertThat(outcome).isEqualTo(UpsDapBlacklistFixOutcome.CREATED)
        with(lastCreateRequest()) {
            assertThat(street1).isEqualTo(FIXED_STREET1)
            assertThat(street2).isEqualTo(FIXED_STREET2)
            assertThat(city).isEqualTo(FIXED_CITY)
            assertThat(state).isEqualTo(LegacyStateOrProvince.OR.name)
            assertThat(postal_code).isEqualTo(FIXED_POSTAL_CODE)
            assertThat(phone).isEqualTo(FIXED_PHONE_NUMBER)
        }
        assertThat(carrierAccountId(fix)).startsWith("ca_")
        assertThat(blacklistDeletedAt(fix)).isNotNull()
        with(storedAddress(fix.addressToken)) {
            assertThat(address1).isEqualTo(STORED_ADDRESS1)
            assertThat(postalCode).isEqualTo(STORED_POSTAL_CODE)
        }
    }

    @Test
    fun `dry run leaves the blacklist row in place and creates no account`() {
        val fix = seedBlacklistedAddressFix()
        val requestCount = upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests.size

        val outcome = fixer.apply(fix, dryRun = true)

        assertThat(outcome).isEqualTo(UpsDapBlacklistFixOutcome.WOULD_CREATE)
        assertThat(upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests).hasSize(requestCount)
        assertThat(carrierAccountId(fix)).isNull()
        assertThat(blacklistDeletedAt(fix)).isNull()
    }

    @Test
    fun `failed account creation leaves the blacklist row in place`() {
        val fix = seedBlacklistedAddressFix()
        upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(
            error = EasyPostError.Error(code = "422", message = "Missing or Invalid Pickup Address."),
        )

        val outcome = fixer.apply(fix, dryRun = false)

        assertThat(outcome).isEqualTo(UpsDapBlacklistFixOutcome.CREATE_FAILED)
        assertThat(carrierAccountId(fix)).isNull()
        assertThat(blacklistDeletedAt(fix)).isNull()
    }

    @Test
    fun `non address EasyPost error leaves the blacklist row in place`() {
        val fix = seedBlacklistedAddressFix()
        upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(
            error = EasyPostError.Error(code = "TIMEOUT_EXCEEDED", message = "An internal timeout was exceeded."),
            statusCode = 504,
        )

        assertCreateFailsAndKeepsBlacklistRow(fix)
    }

    @Test
    fun `empty EasyPost response leaves the blacklist row in place`() {
        val fix = seedBlacklistedAddressFix()
        upsDapGhostAccountEasyPostServiceApi.returnNextCreateUpsDapCarrierAccountSuccessBody(null)

        assertCreateFailsAndKeepsBlacklistRow(fix)
    }

    @Test
    fun `EasyPost response without a carrier account id leaves the blacklist row in place`() {
        val fix = seedBlacklistedAddressFix()
        upsDapGhostAccountEasyPostServiceApi.returnNextCreateUpsDapCarrierAccountSuccessBody(
            validCarrierAccountResponse().copy(id = null),
        )

        assertCreateFailsAndKeepsBlacklistRow(fix)
    }

    @Test
    fun `EasyPost response with an id that is not a carrier account leaves the blacklist row in place`() {
        val fix = seedBlacklistedAddressFix()
        upsDapGhostAccountEasyPostServiceApi.returnNextCreateUpsDapCarrierAccountSuccessBody(
            validCarrierAccountResponse().copy(id = "adr_$ACCOUNT_ID_SUFFIX"),
        )

        assertCreateFailsAndKeepsBlacklistRow(fix)
    }

    @Test
    fun `EasyPost response for a non UPS DAP account leaves the blacklist row in place`() {
        val fix = seedBlacklistedAddressFix()
        upsDapGhostAccountEasyPostServiceApi.returnNextCreateUpsDapCarrierAccountSuccessBody(
            validCarrierAccountResponse().copy(type = "UpsAccount"),
        )

        assertCreateFailsAndKeepsBlacklistRow(fix)
    }

    @Test
    fun `running again skips an address that already has an account`() {
        val fix = seedBlacklistedAddressFix()
        fixer.apply(fix, dryRun = false)
        val requestCount = upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests.size

        val outcome = fixer.apply(fix, dryRun = false)

        assertThat(outcome).isEqualTo(UpsDapBlacklistFixOutcome.ACCOUNT_ALREADY_EXISTS)
        assertThat(upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests).hasSize(requestCount)
    }

    @Test
    fun `skips an inactive address`() {
        val fix = seedBlacklistedAddressFix(active = false)

        val outcome = fixer.apply(fix, dryRun = false)

        assertThat(outcome).isEqualTo(UpsDapBlacklistFixOutcome.SKIPPED_INACTIVE_ADDRESS)
        assertThat(carrierAccountId(fix)).isNull()
        assertThat(blacklistDeletedAt(fix)).isNull()
    }

    private fun assertCreateFailsAndKeepsBlacklistRow(fix: UpsDapBlacklistFix) {
        val outcome = fixer.apply(fix, dryRun = false)

        assertThat(outcome).isEqualTo(UpsDapBlacklistFixOutcome.CREATE_FAILED)
        assertThat(carrierAccountId(fix)).isNull()
        assertThat(blacklistDeletedAt(fix)).isNull()
    }

    private fun validCarrierAccountResponse(): EasyPostCreateUpsDapCarrierAccountResponse {
        return EasyPostCreateUpsDapCarrierAccountResponse(
            id = "ca_$ACCOUNT_ID_SUFFIX",
            object_ = "CarrierAccount",
            type = "UpsDapPlatformAccount",
            readable = "UPSDAPPLATFORM",
        )
    }

    private fun seedBlacklistedAddressFix(active: Boolean = true): UpsDapBlacklistFix {
        val brandToken = shippingBrandSeeder.create()
        val addressToken = shippingAddressSeeder.create(
            address1 = STORED_ADDRESS1,
            city = STORED_CITY,
            state = LegacyStateOrProvince.OR,
            postalCode = STORED_POSTAL_CODE,
            active = active,
        )
        transactor.callPrimary { session ->
            dbBlacklistAddressFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                failureReason = EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS,
                lastFailureMessage = "Missing or Invalid Pickup Address.",
            )
        }
        return UpsDapBlacklistFix(
            brandToken = brandToken,
            addressToken = addressToken,
            street1 = FIXED_STREET1,
            street2 = FIXED_STREET2,
            city = FIXED_CITY,
            postalCode = FIXED_POSTAL_CODE,
            phoneNumber = FIXED_PHONE_NUMBER,
        )
    }

    private fun lastCreateRequest(): EasyPostCreateUpsDapCarrierAccountRequest.UpsDapCarrierAccount {
        return upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests.last().carrier_account!!
    }

    private fun carrierAccountId(fix: UpsDapBlacklistFix): String? {
        return transactor.callPrimaryReadOnly { session ->
            BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = fix.brandToken,
                addressToken = fix.addressToken,
            )?.carrierAccountId
        }
    }

    private fun blacklistDeletedAt(fix: UpsDapBlacklistFix): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbUpsDapCarrierAccountBlackListAddressTable) { blacklistAddresses ->
                addEq(blacklistAddresses.brandToken, fix.brandToken)
                addEq(blacklistAddresses.addressToken, fix.addressToken)
            }.uniqueResult()!!.deletedAt
        }
    }

    private fun storedAddress(addressToken: Token<ADDRESS>): Address {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(ShippingAddressQueries.findByToken(session, addressToken))
        }
    }
}
