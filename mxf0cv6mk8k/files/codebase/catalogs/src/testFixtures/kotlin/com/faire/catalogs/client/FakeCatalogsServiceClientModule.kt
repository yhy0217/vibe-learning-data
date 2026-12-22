package com.faire.catalogs.client

import com.faire.catalogs.client.fake.taxonomy.EventBasedTaxonomyAttributeValueProviderModule
import com.faire.core.misk.inject.KAbstractModule

object FakeCatalogsServiceClientModule : KAbstractModule() {
    override fun configure() {
        install(EventBasedTaxonomyAttributeValueProviderModule)
        install(FakeCatalogsRPCServiceClientModule)
    }
}
