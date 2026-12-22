package com.faire.catalogs

import com.faire.catalogs.products.search.TestCatalogsElasticsearchSearchModule
import com.google.inject.Module
import com.google.inject.util.Modules

object TestCatalogsRealElasticsearchModule :
    Module by Modules.override(TestCatalogsAppModule).with(TestCatalogsElasticsearchSearchModule)
