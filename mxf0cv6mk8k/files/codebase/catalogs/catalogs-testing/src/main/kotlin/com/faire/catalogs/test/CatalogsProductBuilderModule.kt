package com.faire.catalogs.test

import com.faire.catalogs.taxonomy.CatalogsDefaultTaxonomyTypeTestUtilModule
import com.faire.catalogs.test.product.LocalProductBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder

@TagProductArea(ProductArea.CATALOGS_MIGRATION)
object CatalogsProductBuilderModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsDefaultTaxonomyTypeTestUtilModule)
        install(CatalogsConstructedProductLoaderModule)

        bind<ProductBuilder>().to<LocalProductBuilder>()
        bind<TestProductImageCreator>().to<ReplicationBasedTestProductImageCreator>()
    }
}
