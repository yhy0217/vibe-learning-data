package com.faire.third_party_billing

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.third_party_billing.ThirdPartyBillingProfileService

object ThirdPartyBillingProfileServiceModule : KAbstractModule() {
    override fun configure() {
        bind<ThirdPartyBillingProfileService>().to<RealThirdPartyBillingProfileService>()
    }
}
