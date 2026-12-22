package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.RetailerGooglePlaceQueries
import com.faire.layout.persistence.RetailerPersonalizationSignalQueries
import com.faire.persistence.Transactor
import com.faire.retailers.CoreRetailerSetting.USE_LAYOUT_LOCAL_ONLINE_GST_CLASSIFICATION_260513
import com.faire.retailers.nux.NuxRetailerOnlineGstClassificationDataProvider
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRetailerGoogleStoreTypeDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val layoutOnlineGstClassificationDataProvider: LayoutOnlineGstClassificationDataProvider,
    private val nuxRetailerOnlineGstClassificationDataProvider: NuxRetailerOnlineGstClassificationDataProvider,
    private val settings: Settings,
) : RetailerGoogleStoreTypeFetcher.DataLoader {
    override fun getRetailerGoogleStoreType(retailerToken: Token<RETAILER>): String? {
        return transactor.callPrimaryReadOnly { session ->
            RetailerGooglePlaceQueries.getRetailerGoogleStoreType(session, retailerToken)
        }
    }

    override fun getRetailerGoogleStoreTypeFromSignUp(retailerToken: Token<RETAILER>): String? {
        return transactor.callPrimaryReadOnly { session ->
            RetailerPersonalizationSignalQueries.findPrimaryGoogleStoreTypeByRetailerToken(session, retailerToken)
        }
    }

    /**
     * Reads from the layout-local `layout.nux_retailer_online_gst_classification` projection
     * when [USE_LAYOUT_LOCAL_ONLINE_GST_CLASSIFICATION_260513] is on; otherwise falls back to
     * the cross-service `backend.nux_retailer_online_gst_classification_v2` table.
     *
     * The toggle is the cutover switch: we deploy with it OFF, run the backfill to seed the
     * projection from historical rows, then flip it ON. Once flipped and stable, the temporary
     * IAM grant on the backend table can be revoked and the backend-table fallback removed.
     */
    override fun getOnlineClassifierGoogleStoreType(retailerToken: Token<RETAILER>): String? {
        return if (settings.get(USE_LAYOUT_LOCAL_ONLINE_GST_CLASSIFICATION_260513)) {
            layoutOnlineGstClassificationDataProvider.getGoogleStoreType(retailerToken)
        } else {
            nuxRetailerOnlineGstClassificationDataProvider.getGoogleStoreType(retailerToken.id)
        }
    }
}
