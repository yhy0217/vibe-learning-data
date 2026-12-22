package com.faire.catalogs.category_tree.persistence.queries

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryNavigationCriteria
import com.faire.common.TokenType.CATEGORY_NAVIGATION_CRITERIA
import com.faire.persistence.EntityWithTokenQueries

object CategoryNavigationCriteriaQueries :
    EntityWithTokenQueries<DbCatalogCategoryNavigationCriteria, CATEGORY_NAVIGATION_CRITERIA>(
        DbCatalogCategoryNavigationCriteria::class.java,
    )
