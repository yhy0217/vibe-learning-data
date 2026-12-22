package com.faire.catalogs.taxonomy

import com.faire.core.misk.inject.KAbstractModule
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil

object CatalogsDefaultTaxonomyTypeTestUtilModule : KAbstractModule() {
    override fun configure() {
        bind<DefaultTaxonomyTypeTestUtil>().to<CatalogsDefaultTaxonomyTypeTestUtil>()
    }
}
