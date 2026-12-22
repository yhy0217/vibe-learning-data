package com.faire.shipping.backfills.ups_dap

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.core.common.NotifyAfter
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.shipments.BrandShippingAddressUpsDapCarrierAccountQueries
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddressTable
import com.faire.shipments.UpsDapCarrierAccountBlacklistAddressQueries
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Optional
import javax.servlet.http.HttpServletRequest

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
@NotifyAfter("2027-01-31")
internal class UpsDapBlacklistFixBackfill @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fixer: UpsDapBlacklistFixer,
    private val actionScoper: ActionScoper,
) : YawnParameterizedBackfill<DbUpsDapCarrierAccountBlackListAddress, UpsDapBlacklistFixBackfill.Params>() {
    override fun transactor(): Transactor = transactor

    override fun validate(config: BaseBackfillConfig<Params>): CreateBackfillConfig {
        val fixes = UpsDapBlacklistFixParser.parse(config.parameters.fixesJson)
        val unmatchedFixes = fixes.filterNot { fix -> hasBlacklistRowOrCarrierAccount(fix) }
        require(unmatchedFixes.isEmpty()) {
            "No active blacklist row or UPS DAP account for brand/address pairs " +
                unmatchedFixes.map { "${it.brandToken.id}/${it.addressToken.id}" }
        }
        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbUpsDapCarrierAccountBlackListAddress, *> {
        val addressTokens = UpsDapBlacklistFixParser.parse(config.parameters.fixesJson).map { it.addressToken }
        return session.createYawnCriteria(DbUpsDapCarrierAccountBlackListAddressTable) { blacklistAddresses ->
            addIn(blacklistAddresses.addressToken, addressTokens)
            addIsNull(blacklistAddresses.deletedAt)
        }
    }

    override fun runBatch(keys: List<Id<DbUpsDapCarrierAccountBlackListAddress>>, config: BackfillConfig<Params>) {
        val fixesByBrandAndAddress = UpsDapBlacklistFixParser.parse(config.parameters.fixesJson)
            .associateBy { it.brandToken to it.addressToken }
        actionScoper.with(mapOf(seedMapEntry(Optional.empty<HttpServletRequest>()))) {
            val brandAndAddressTokens = transactor.callPrimaryReadOnly { session ->
                session.createYawnCriteria(DbUpsDapCarrierAccountBlackListAddressTable) { blacklistAddresses ->
                    addIn(blacklistAddresses.id, keys)
                }.list().map { it.brandToken to it.addressToken }
            }
            for ((brandToken, addressToken) in brandAndAddressTokens) {
                val fix = fixesByBrandAndAddress[brandToken to addressToken]
                if (fix == null) {
                    logger.warn(
                        message = "UpsDapBlacklistFixBackfill: no fix for blacklisted address, skipping",
                        metadata = mapOf("brandToken" to brandToken.id, "addressToken" to addressToken.id),
                    )
                    continue
                }
                fixer.apply(fix, config.dryRun)
            }
        }
    }

    private fun hasBlacklistRowOrCarrierAccount(fix: UpsDapBlacklistFix): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            UpsDapCarrierAccountBlacklistAddressQueries.existsByBrandTokenAndAddressToken(
                session = session,
                brandToken = fix.brandToken,
                addressToken = fix.addressToken,
            ) || BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = fix.brandToken,
                addressToken = fix.addressToken,
            ) != null
        }
    }

    data class Params(
        @Description(
            "JSON array of fixes, one per blacklisted address: " +
                "[{\"brandToken\": \"b_...\", \"addressToken\": \"a_...\", \"street1\": \"...\", " +
                "\"street2\": \"...\" (optional), \"city\": \"...\", \"postalCode\": \"...\", \"phoneNumber\": \"...\"}]",
        )
        val fixesJson: String = "",
    )
}
