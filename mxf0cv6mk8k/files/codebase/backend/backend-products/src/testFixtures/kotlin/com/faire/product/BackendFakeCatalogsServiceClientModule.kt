package com.faire.product

import com.faire.catalogs.client.CatalogsServiceClientModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.taxonomy.BackendTaxonomyAttributeValueProviderModule
import com.google.inject.Module
import com.google.inject.util.Modules

object BackendFakeCatalogsServiceClientModule : Module by Modules.override(CatalogsServiceClientModule)
    .with(BackendTaxonomyFakeCatalogsServiceClientModule)

/**
 * Overrides the default [ServiceEventFixture]-based functions for data that is owned by backend services for the catalogs fakes.
 */
private object BackendTaxonomyFakeCatalogsServiceClientModule : Module by Modules.override(FakeCatalogsServiceClientModule)
    .with(
        BackendTaxonomyAttributeValueProviderModule,
    )
