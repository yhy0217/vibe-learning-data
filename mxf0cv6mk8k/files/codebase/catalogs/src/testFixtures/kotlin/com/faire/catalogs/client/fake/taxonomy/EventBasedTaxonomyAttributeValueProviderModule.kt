package com.faire.catalogs.client.fake.taxonomy

import com.faire.core.misk.inject.KAbstractModule

object EventBasedTaxonomyAttributeValueProviderModule : KAbstractModule() {
    override fun configure() {
        bind<TaxonomyAttributeValueProvider>().to<ServiceEventFixtureTaxonomyAttributeValueProvider>()
    }
}
