package com.faire.catalogs.false_oos

import com.faire.catalogs.false_oos.endpoint.FalseOosBannerAction
import com.faire.catalogs.false_oos.endpoint.FalseOosExclusionsAction
import com.faire.catalogs.false_oos.endpoint.FalseOosProductsAction
import com.faire.catalogs.false_oos.events.RestockEventListener
import com.faire.catalogs.false_oos.persistence.entities.DbFalseOosProductOptionExclusion
import com.faire.catalogs.false_oos.service.FalseOosDetectionService
import com.faire.catalogs.false_oos.service.FalseOosInventoryDataLoader
import com.faire.catalogs.false_oos.service.RealFalseOosDetectionDataLoader
import com.faire.catalogs.false_oos.service.RealFalseOosInventoryDataLoader
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

/**
 * Guice module that registers the [DbFalseOosProductOptionExclusion] entity and binds the
 * production [FalseOosDetectionService.DataLoader] used by the detection flow plus the
 * [FalseOosInventoryDataLoader] used by [FalseOosProductsAction].
 *
 * WebAction installs (e.g. [FalseOosBannerAction], [FalseOosProductsAction],
 * [FalseOosExclusionsAction]) and the [RestockEventListener] live in
 * [FalseOosWebActionsModule], which is loaded only by the production
 * [com.faire.catalogs.CatalogsModule] — not by [com.faire.catalogs.TestCatalogsAppModule]. That
 * keeps their transitive ES dependencies (via `WebBridgeInStockLookup`) out of every test's
 * Guice graph.
 *
 * `FalseOosExclusionService` and `FalseOosBannerCache` are auto-discovered as `@Singleton`
 * bindings by Guice, so no explicit binding is needed here.
 */
object FalseOosModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbFalseOosProductOptionExclusion::class,
    )

    override fun configureOther() {
        bind<FalseOosDetectionService.DataLoader>().to<RealFalseOosDetectionDataLoader>()
        bind<FalseOosInventoryDataLoader>().to<RealFalseOosInventoryDataLoader>()
    }
}
