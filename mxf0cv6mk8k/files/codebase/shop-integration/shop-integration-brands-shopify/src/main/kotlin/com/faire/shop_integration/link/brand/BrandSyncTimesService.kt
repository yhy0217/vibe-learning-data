package com.faire.shop_integration.link.brand

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.shop_integration.GetSyncTimesResponse
import com.faire.shop_integration.syncpos.SyncTimesResolver
import com.faire.syncjobs.configs.SyncConfig
import com.faire.syncjobs.configs.SyncConfigService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandSyncTimesService @Inject internal constructor(
    private val syncConfigService: SyncConfigService,
    private val transactor: Transactor,
) {
    fun getFaireSyncTimes(
        brandTokenString: String,
        faireSyncConfigs: List<SyncConfig>,
    ): List<GetSyncTimesResponse.SyncTimes> {
        val syncConfigMap = faireSyncConfigs.associateWith { syncConfig ->
            syncConfigService.getReadOnlySyncConfig(syncConfig)
        }

        val brandToken = brandTokenString.toToken<BRAND>()

        return transactor.callPrimaryReadOnly { session ->
            if (!BrandLinkQueries.hasActiveLinkStateByBrandToken(session, brandToken)) {
                return@callPrimaryReadOnly listOf()
            }

            faireSyncConfigs.map { syncConfig ->
                val syncTime = SyncTimesResolver.resolveSyncTimes(session, brandToken, syncConfigMap.getValue(syncConfig))
                GetSyncTimesResponse.SyncTimes(
                    uniqueIdentifierName = syncTime.uniqueIdentifierName,
                    timestampIterator = syncTime.timestampIterator,
                    isEnabled = syncTime.isEnabled,
                    jobRunIntervalSeconds = syncTime.jobRunIntervalSeconds,
                )
            }
        }
    }

    fun getShopifySyncTimes(
        brandTokenString: String,
        posLinkShopifySyncConfigs: List<SyncConfig>,
        brandLinkShopifySyncConfigs: List<SyncConfig>,
    ): List<GetSyncTimesResponse.SyncTimes> {
        val syncConfigMap = (posLinkShopifySyncConfigs + brandLinkShopifySyncConfigs).associateWith { syncConfig ->
            syncConfigService.getReadOnlySyncConfig(syncConfig)
        }

        val (posLinkToken, brandLinkToken) = transactor.callPrimary { session ->
            val brandLink = BrandLinkQueries.findActiveByBrandToken(session, brandTokenString.toToken())
            brandLink?.pos_link?.token to brandLink?.token
        }

        if (posLinkToken == null || brandLinkToken == null) {
            return listOf()
        }

        val syncTimes = transactor.callPrimaryReadOnly { session ->
            val posLinkSyncTimes = posLinkShopifySyncConfigs.map { syncConfig ->
                SyncTimesResolver.resolveSyncTimes(session, posLinkToken, syncConfigMap.getValue(syncConfig))
            }
            val brandLinkSyncTimes = brandLinkShopifySyncConfigs.map { syncConfig ->
                SyncTimesResolver.resolveSyncTimes(session, brandLinkToken, syncConfigMap.getValue(syncConfig))
            }
            posLinkSyncTimes + brandLinkSyncTimes
        }

        return syncTimes.map { syncTime ->
            GetSyncTimesResponse.SyncTimes(
                uniqueIdentifierName = syncTime.uniqueIdentifierName,
                timestampIterator = syncTime.timestampIterator,
                isEnabled = syncTime.isEnabled,
                jobRunIntervalSeconds = syncTime.jobRunIntervalSeconds,
            )
        }
    }
}
