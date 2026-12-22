package com.faire.shipping.backfills.ups_dap

import com.faire.UpsDapGhostCarrierChildUser
import com.faire.api.ApiException
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecute
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.shipments.BrandShippingAddressUpsDapCarrierAccountQueries
import com.faire.shipments.DbBrandShippingAddressUpsDapCarrierAccount
import com.faire.shipments.UpsDapCarrierAccountBlacklistAddressQueries
import com.faire.shipments.backend_views.MigratingShippingBrandQueries
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource.CREATE_CARRIER_ACCOUNT
import com.faire.shipments.ups_dap.UpsDapCarrierAccountRequests
import com.faire.vendor.easypost.api.EasyPostResponseProcessor
import com.faire.vendor.easypost.api.UpsDapGhostAccountEasyPostServiceApi
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

internal enum class UpsDapBlacklistFixOutcome {
    CREATED,
    WOULD_CREATE,
    CREATE_FAILED,
    ACCOUNT_ALREADY_EXISTS,
    SKIPPED_INACTIVE_ADDRESS,
}

@Singleton
internal class UpsDapBlacklistFixer @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
    @UpsDapGhostCarrierChildUser private val upsDapGhostAccountApi: UpsDapGhostAccountEasyPostServiceApi,
    private val easyPostResponseProcessor: EasyPostResponseProcessor,
    private val dbCarrierAccountFactory: DbBrandShippingAddressUpsDapCarrierAccount.Factory,
) {
    fun apply(fix: UpsDapBlacklistFix, dryRun: Boolean): UpsDapBlacklistFixOutcome {
        val (hasCarrierAccount, address, brand) = transactor.callPrimaryReadOnly { session ->
            Triple(
                BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                    session = session,
                    brandToken = fix.brandToken,
                    addressToken = fix.addressToken,
                ) != null,
                wireAdapter.toWire(ShippingAddressQueries.findByToken(session, fix.addressToken)),
                MigratingShippingBrandQueries.findByToken(session, fix.brandToken).let { BrandContact(it.name, it.emailAddress) },
            )
        }
        val outcome = when {
            hasCarrierAccount -> UpsDapBlacklistFixOutcome.ACCOUNT_ALREADY_EXISTS
            address.active != true -> UpsDapBlacklistFixOutcome.SKIPPED_INACTIVE_ADDRESS
            dryRun -> UpsDapBlacklistFixOutcome.WOULD_CREATE
            else -> {
                val createdAccount = createCarrierAccount(fix, fix.applyTo(address), brand)
                if (createdAccount == null) {
                    UpsDapBlacklistFixOutcome.CREATE_FAILED
                } else {
                    saveAccountAndClearBlacklist(fix, createdAccount)
                    UpsDapBlacklistFixOutcome.CREATED
                }
            }
        }
        logger.info(
            message = "UpsDapBlacklistFixBackfill: $outcome",
            metadata = mapOf(
                "brandToken" to fix.brandToken.id,
                "addressToken" to fix.addressToken.id,
            ),
        )
        return outcome
    }

    private fun createCarrierAccount(
        fix: UpsDapBlacklistFix,
        fixedAddress: Address,
        brand: BrandContact,
    ): CreatedCarrierAccount? {
        val request = UpsDapCarrierAccountRequests.build(
            address = fixedAddress,
            companyName = brand.name,
            contactName = brand.name,
            email = brand.emailAddress,
        )
        val response = try {
            val result = upsDapGhostAccountApi.createUpsDapCarrierAccount(request).safeExecute(logErrors = false)
            if (result.isSuccess() && result.success == null) {
                null
            } else {
                easyPostResponseProcessor.handleEasyPostResponse(response = result, apiSource = CREATE_CARRIER_ACCOUNT)
            }
        } catch (e: EasyPostShipmentServiceException) {
            logCreateFailure(fix, failure = e.type.name)
            return null
        } catch (e: ApiException) {
            logCreateFailure(fix, failure = e.javaClass.simpleName)
            return null
        }
        val carrierAccountId = response?.let { UpsDapCarrierAccountRequests.validCarrierAccountId(it) }
        if (response == null || carrierAccountId == null) {
            logCreateFailure(fix, failure = "NO_VALID_CARRIER_ACCOUNT")
            return null
        }
        return CreatedCarrierAccount(carrierAccountId, response.credentials?.account_number)
    }

    private fun saveAccountAndClearBlacklist(fix: UpsDapBlacklistFix, createdAccount: CreatedCarrierAccount) {
        transactor.callPrimary { session ->
            dbCarrierAccountFactory.create(
                session = session,
                brandToken = fix.brandToken,
                addressToken = fix.addressToken,
                carrierAccountId = createdAccount.carrierAccountId,
                accountNumber = createdAccount.accountNumber,
            )
            UpsDapCarrierAccountBlacklistAddressQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = fix.brandToken,
                addressToken = fix.addressToken,
            )?.let { dbBlacklistAddress ->
                dbBlacklistAddress.markDeleted(clock.currentDateTime())
                session.update(dbBlacklistAddress)
            }
        }
    }

    private data class BrandContact(val name: String, val emailAddress: String?)

    private data class CreatedCarrierAccount(val carrierAccountId: String, val accountNumber: String?)

    private fun logCreateFailure(fix: UpsDapBlacklistFix, failure: String) {
        logger.warn(
            message = "UpsDapBlacklistFixBackfill: UPS DAP account creation failed",
            metadata = mapOf(
                "brandToken" to fix.brandToken.id,
                "addressToken" to fix.addressToken.id,
                "failure" to failure,
            ),
        )
    }
}
