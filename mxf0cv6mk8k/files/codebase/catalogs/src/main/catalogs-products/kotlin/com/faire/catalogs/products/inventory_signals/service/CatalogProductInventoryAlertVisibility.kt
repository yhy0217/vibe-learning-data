package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct

internal fun DbCatalogProduct.isPublishedAndNotDeleted(): Boolean = !states.isDeleted && states.isPublished
