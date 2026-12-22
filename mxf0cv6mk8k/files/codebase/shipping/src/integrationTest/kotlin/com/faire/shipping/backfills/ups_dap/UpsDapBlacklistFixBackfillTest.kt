package com.faire.shipping.backfills.ups_dap

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.address.LegacyStateOrProvince
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.BrandShippingAddressUpsDapCarrierAccountQueries
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddressTable
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.vendor.easypost.FakeUpsDapGhostAccountEasyPostServiceApi
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.Optional
import javax.servlet.http.HttpServletRequest

private const val BACKFILL_ID = "test-backfill"
private const val FIXED_STREET1 = "1 TEST WAY"
private const val FIXED_CITY = "TESTVILLE"
private const val FIXED_POSTAL_CODE = "00000"
private const val FIXED_PHONE_NUMBER = "5555550100"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UpsDapBlacklistFixBackfillTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var backfila: Backfila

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
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var backfill: UpsDapBlacklistFixBackfill

    private val gson = Gson()

    @Test
    fun `wet run creates accounts for the addresses in the parameter and leaves other blacklisted addresses alone`() {
        val first = seedBlacklistedAddress()
        val second = seedBlacklistedAddress()
        val notInParameter = seedBlacklistedAddress()

        backfila.createWetRun<UpsDapBlacklistFixBackfill>(parameters = params(first, second)).execute()

        assertThat(carrierAccountId(first)).startsWith("ca_")
        assertThat(carrierAccountId(second)).startsWith("ca_")
        assertThat(blacklistDeletedAt(first)).isNotNull()
        assertThat(blacklistDeletedAt(second)).isNotNull()
        assertThat(carrierAccountId(notInParameter)).isNull()
        assertThat(blacklistDeletedAt(notInParameter)).isNull()
        assertThat(upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests.takeLast(2))
            .allSatisfy { request ->
                with(request.carrier_account!!) {
                    assertThat(street1).isEqualTo(FIXED_STREET1)
                    assertThat(city).isEqualTo(FIXED_CITY)
                    assertThat(postal_code).isEqualTo(FIXED_POSTAL_CODE)
                    assertThat(phone).isEqualTo(FIXED_PHONE_NUMBER)
                }
            }
    }

    @Test
    fun `fix whose brand does not match the blacklist row fails the run before anything is written`() {
        val blacklisted = seedBlacklistedAddress()
        val wrongBrandToken = shippingBrandSeeder.create()
        val wrongPair = wrongBrandToken to blacklisted.second

        assertThatThrownBy {
            backfila.createWetRun<UpsDapBlacklistFixBackfill>(parameters = params(wrongPair))
        }.isIllegalArgumentException(
            "No active blacklist row or UPS DAP account for brand/address pairs " +
                "[${wrongBrandToken.id}/${blacklisted.second.id}]",
        )
        assertThat(carrierAccountId(blacklisted)).isNull()
        assertThat(blacklistDeletedAt(blacklisted)).isNull()
    }

    @Test
    fun `rerun after a successful run is accepted and creates nothing`() {
        val blacklisted = seedBlacklistedAddress()
        backfila.createWetRun<UpsDapBlacklistFixBackfill>(parameters = params(blacklisted)).execute()
        val requestCount = createRequestCount()

        backfila.createWetRun<UpsDapBlacklistFixBackfill>(parameters = params(blacklisted)).execute()

        assertThat(createRequestCount()).isEqualTo(requestCount)
        assertThat(carrierAccountId(blacklisted)).startsWith("ca_")
    }

    @Test
    fun `blacklist row for another brand at the same address is skipped`() {
        val fixed = seedBlacklistedAddress()
        val otherBrand = seedBlacklistRow(fixed.second)

        backfila.createWetRun<UpsDapBlacklistFixBackfill>(parameters = params(fixed)).execute()

        assertThat(carrierAccountId(fixed)).startsWith("ca_")
        assertThat(carrierAccountId(otherBrand)).isNull()
        assertThat(blacklistDeletedAt(otherBrand)).isNull()
    }

    @Test
    fun `validate works from inside an existing action scope like PrepareBackfill on shipping-worker`() {
        val blacklisted = seedBlacklistedAddress()
        val config = BackfillConfig(
            parameters = params(blacklisted),
            parametersMap = mapOf(),
            dryRun = false,
            backfillId = BACKFILL_ID,
        )

        inExistingActionScope { backfill.validate(config) }
        backfila.createWetRun<UpsDapBlacklistFixBackfill>(parameters = params(blacklisted)).execute()

        assertThat(carrierAccountId(blacklisted)).startsWith("ca_")
        assertThat(blacklistDeletedAt(blacklisted)).isNotNull()
    }

    @Test
    fun `dry run writes nothing`() {
        val blacklisted = seedBlacklistedAddress()
        val requestCount = createRequestCount()

        backfila.createDryRun<UpsDapBlacklistFixBackfill>(parameters = params(blacklisted)).execute()

        assertThat(createRequestCount()).isEqualTo(requestCount)
        assertThat(carrierAccountId(blacklisted)).isNull()
        assertThat(blacklistDeletedAt(blacklisted)).isNull()
    }

    @Test
    fun `invalid fixes parameter fails the run before anything is written`() {
        val blacklisted = seedBlacklistedAddress()
        val missingCity = gson.toJson(
            listOf(
                mapOf(
                    "brandToken" to blacklisted.first.id,
                    "addressToken" to blacklisted.second.id,
                    "street1" to FIXED_STREET1,
                    "postalCode" to FIXED_POSTAL_CODE,
                    "phoneNumber" to FIXED_PHONE_NUMBER,
                ),
            ),
        )

        assertThatThrownBy {
            backfila.createWetRun<UpsDapBlacklistFixBackfill>(
                parameters = UpsDapBlacklistFixBackfill.Params(fixesJson = missingCity),
            )
        }.isIllegalArgumentException("fixes[0].city is required")
        assertThat(carrierAccountId(blacklisted)).isNull()
        assertThat(blacklistDeletedAt(blacklisted)).isNull()
    }

    private fun seedBlacklistedAddress(): Pair<Token<BRAND>, Token<ADDRESS>> {
        val addressToken = shippingAddressSeeder.create(
            address1 = "1 Test Way Building",
            city = "Testville",
            state = LegacyStateOrProvince.OR,
            postalCode = "00001",
        )
        return seedBlacklistRow(addressToken)
    }

    private fun seedBlacklistRow(addressToken: Token<ADDRESS>): Pair<Token<BRAND>, Token<ADDRESS>> {
        val brandToken = shippingBrandSeeder.create()
        transactor.callPrimary { session ->
            dbBlacklistAddressFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                failureReason = EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS,
                lastFailureMessage = "Missing or Invalid Pickup Address.",
            )
        }
        return brandToken to addressToken
    }

    private fun inExistingActionScope(block: () -> Unit) {
        actionScoper.with(mapOf(seedMapEntry(Optional.empty<HttpServletRequest>())), block = block)
    }

    private fun createRequestCount(): Int = upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests.size

    private fun params(vararg blacklisted: Pair<Token<BRAND>, Token<ADDRESS>>): UpsDapBlacklistFixBackfill.Params {
        val fixes = blacklisted.map { (brandToken, addressToken) ->
            mapOf(
                "brandToken" to brandToken.id,
                "addressToken" to addressToken.id,
                "street1" to FIXED_STREET1,
                "city" to FIXED_CITY,
                "postalCode" to FIXED_POSTAL_CODE,
                "phoneNumber" to FIXED_PHONE_NUMBER,
            )
        }
        return UpsDapBlacklistFixBackfill.Params(fixesJson = gson.toJson(fixes))
    }

    private fun carrierAccountId(blacklisted: Pair<Token<BRAND>, Token<ADDRESS>>): String? {
        return transactor.callPrimaryReadOnly { session ->
            BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = blacklisted.first,
                addressToken = blacklisted.second,
            )?.carrierAccountId
        }
    }

    private fun blacklistDeletedAt(blacklisted: Pair<Token<BRAND>, Token<ADDRESS>>): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbUpsDapCarrierAccountBlackListAddressTable) { blacklistAddresses ->
                addEq(blacklistAddresses.brandToken, blacklisted.first)
                addEq(blacklistAddresses.addressToken, blacklisted.second)
            }.uniqueResult()!!.deletedAt
        }
    }
}
