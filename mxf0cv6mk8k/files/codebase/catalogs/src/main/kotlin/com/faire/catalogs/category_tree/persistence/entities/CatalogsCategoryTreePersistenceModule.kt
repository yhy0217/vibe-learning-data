package com.faire.catalogs.category_tree.persistence.entities

import com.faire.core.event.PublishableEntityModule
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object CatalogsCategoryTreePersistenceModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogCategoryNavigationCriteria::class,
        DbCatalogCategoryTreeNode::class,
        DbCatalogCategoryTreeNode.DbLocalizedData::class,
        DbCatalogCategoryTreeNodeBrand::class,
        DbCatalogCategoryTreeNodeImageJoin::class,
        DbCatalogCategoryTreeNodeNavigationCriteria::class,
        DbCatalogCategoryTreeNodeProduct::class,
        DbCatalogCategoryTreeNodeTaxonomyType::class,
    )

    override fun configureOther() {
        install(PublishableEntityModule<DbCatalogCategoryTreeNodeProduct>())
    }
}
