package com.faire.shipping.shipping_profile.ddp

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shipments.shipping_profile.BrandShippingPreferenceQueries
import com.faire.shipments.shipping_profile.DbBrandShippingPreference
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
class BrandDdpWhitelistService @Inject internal constructor(
    private val transactor: Transactor,
    private val brandShippingPreferenceFactory: DbBrandShippingPreference.Factory,
) {
    fun getDdpWhitelisted(brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)?.ddpWhitelisted ?: false
        }
    }

    fun setDdpWhitelisted(brandToken: Token<BRAND>, ddpWhitelisted: Boolean) {
        transactor.callPrimary { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
                ?: brandShippingPreferenceFactory.create(
                    session = session,
                    brandToken = brandToken,
                    ddpWhitelisted = ddpWhitelisted,
                )
            preference.ddpWhitelisted = ddpWhitelisted
            session.update(preference)
        }
    }
}
