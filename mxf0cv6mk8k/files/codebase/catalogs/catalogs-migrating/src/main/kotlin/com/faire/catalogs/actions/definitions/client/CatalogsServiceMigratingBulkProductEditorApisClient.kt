package com.faire.catalogs.actions.definitions.client

import com.faire.catalogs.actions.definitions.ClearProductTaxProfileMigratingAction
import com.faire.catalogs.actions.definitions.GetBrandProductsMigratingAction
import com.faire.catalogs.actions.definitions.GetSelectedProductTokensMigratingAction
import com.faire.catalogs.actions.definitions.UpdateBrandProductMigratingAction
import com.faire.catalogs.actions.definitions.UpdateProductTaxProfileMigratingAction

/**
 * Represents the interface of APIs that are migrating between catalogs service and the monolith.
 */
interface CatalogsServiceMigratingBulkProductEditorApisClient :
    ClearProductTaxProfileMigratingAction,
    GetBrandProductsMigratingAction,
    GetSelectedProductTokensMigratingAction,
    UpdateBrandProductMigratingAction,
    UpdateProductTaxProfileMigratingAction
