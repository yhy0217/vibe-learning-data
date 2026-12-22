package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductImportPreference
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.PROCESSED
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyProductAutoSyncTestHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val settingsMutator: SettingsMutator,
    private val dbPosProductImportPreferenceFactory: DbPosProductImportPreference.Factory,
) {
    fun disableProductStatusSyncFeatureForNewIntegrations() {
        // we need to disable new integrations to avoid interference
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    fun markProductPreferencesAs(
        posLinkId: Id<DbPosLink>,
        externalIds: Set<String>,
        importToFaire: Boolean,
        setByUser: Boolean? = null,
        preferenceState: PosProductImportPreferenceState = PosProductImportPreferenceState.REQUESTED,
    ) {
        transactor.callPrimary { session ->
            val dbPosProducts = PosProductQueries.findByExternalIds(
                session = session,
                posLinkId = posLinkId,
                externalIds = externalIds,
            )

            dbPosProducts.map { dbPosProduct ->
                val dbPosProductImportPreference = PosProductImportPreferenceQueries.getByPosProductId(
                    session = session,
                    posLinkId = posLinkId,
                    posProductId = dbPosProduct.id,
                )

                if (dbPosProductImportPreference != null) {
                    dbPosProductImportPreference.importToFaire = importToFaire
                    dbPosProductImportPreference.state = preferenceState
                    if (setByUser != null) {
                        dbPosProductImportPreference.setByUser = setByUser
                    }
                    session.update(dbPosProductImportPreference)
                } else {
                    dbPosProductImportPreferenceFactory.create(
                        session = session,
                        posLinkId = posLinkId,
                        dbPosProduct = dbPosProduct,
                        importToFaire = importToFaire,
                        state = preferenceState,
                        setByUser = setByUser ?: true,
                    )
                }
            }
        }
    }

    fun assertThatAllExternalIdPreferencesAre(
        posLinkId: Id<DbPosLink>,
        externalIds: Set<String>,
        posProductImportPreferenceState: PosProductImportPreferenceState = PROCESSED,
        importToFaire: Boolean,
        setByUser: Boolean = true,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosProductImportPreferences = PosProductImportPreferenceQueries.findAllByPosLinkId(
                session = session,
                posLinkId = posLinkId,
            )

            assertThat(dbPosProductImportPreferences.mapToSet { it.posProductExternalId })
                .containsAll(externalIds)

            val dbPosProductImportPreferencesFromExternalIds = dbPosProductImportPreferences
                .filter { it.posProductExternalId in externalIds }

            for (dbPosProductImportPreference in dbPosProductImportPreferencesFromExternalIds) {
                assertThat(dbPosProductImportPreference.state).isEqualTo(posProductImportPreferenceState)
                assertThat(dbPosProductImportPreference.importToFaire).isEqualTo(importToFaire)
                assertThat(dbPosProductImportPreference.setByUser).isEqualTo(setByUser)
            }
        }
    }

    fun assertThatThereAreNoImportPreferenceSetForPosProducts(
        posLinkId: Id<DbPosLink>,
        externalIds: Set<String>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosProductImportPreferences = PosProductImportPreferenceQueries.findAllByPosLinkId(
                session = session,
                posLinkId = posLinkId,
            )

            assertThat(dbPosProductImportPreferences.mapToSet { it.posProductExternalId })
                .doesNotContainAnyElementsOf(externalIds)
        }
    }
}
