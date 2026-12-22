package com.faire.seo

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.layout.seo.MiskRobotsHeaderSetter
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import misk.inject.KInstallOnceModule

object SeoModule : KInstallOnceModule() {
    override fun configure() {
        install(CoreSeoTopCategoriesModule)
        install(CorePrerenderValidatorModule)

        bind<CategoryMetaTagsFetcher.DataLoader>().to<LayoutCategoryMetaTagsFetcherDataLoader>()
        bind<ProductTypeDisplayNameResolver>().to<LayoutProductTypeDisplayNameResolver>()
        bind<ProductLocalizedDataFetcher>().to<LayoutProductLocalizedDataFetcher>()
        bind<ProductTypeFilterKeyResolver>().to<LayoutProductTypeFilterKeyResolver>()
        bind<ProductTypeSlugToGroupNameCache>().to<LayoutProductTypeSlugToGroupNameCache>()
        bind<RobotsHeaderSetter>().to<MiskRobotsHeaderSetter>()
        bind<ArticleSchemaGenerator>().to<RealArticleSchemaGenerator>()

        install(S3DatasourceBackfillModule.create<DiscoverPageImageResultsBackfill>())
    }
}
