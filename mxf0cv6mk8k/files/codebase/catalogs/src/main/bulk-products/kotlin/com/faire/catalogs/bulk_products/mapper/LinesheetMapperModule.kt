package com.faire.catalogs.bulk_products.mapper

import com.faire.catalogs.bulk_products.mapper.config.service.EtsyLinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.mapper.config.service.FaireLegacyMultiImageColumnLinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.mapper.config.service.LinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.mapper.config.service.N41LinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.mapper.config.service.ShopifyLinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.mapper.config.service.WooCommerceLinesheetMapperConfigProvider
import com.faire.core.misk.inject.KAbstractModule
import com.faire.mapper.MapperModule
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType

internal object LinesheetMapperModule : KAbstractModule() {
    override fun configure() {
        install(MapperModule)

        newMapBinder<LinesheetConfigType, LinesheetMapperConfigProvider>().apply {
            addBinding(LinesheetConfigType.ETSY_LINESHEET).to<EtsyLinesheetMapperConfigProvider>()
            addBinding(LinesheetConfigType.WOO_COMMERCE_LINESHEET).to<WooCommerceLinesheetMapperConfigProvider>()
            addBinding(LinesheetConfigType.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET)
                .to<FaireLegacyMultiImageColumnLinesheetMapperConfigProvider>()
            addBinding(LinesheetConfigType.SHOPIFY_LINESHEET)
                .to<ShopifyLinesheetMapperConfigProvider>()
            addBinding(LinesheetConfigType.N41_LINESHEET)
                .to<N41LinesheetMapperConfigProvider>()
        }
    }
}
