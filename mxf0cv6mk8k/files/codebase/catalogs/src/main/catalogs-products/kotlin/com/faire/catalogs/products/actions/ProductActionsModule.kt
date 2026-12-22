package com.faire.catalogs.products.actions

import com.faire.catalogs.brand_product_tags.endpoint.CreateBrandProductTagAction
import com.faire.catalogs.brand_product_tags.endpoint.DeleteBrandProductTagAssociationAction
import com.faire.catalogs.brand_product_tags.endpoint.GetAllBrandProductTagsAction
import com.faire.catalogs.brand_product_tags.endpoint.GetAssociatedBrandProductTagsAction
import com.faire.catalogs.brand_product_tags.endpoint.GetBrandProductTagsForProductsAction
import com.faire.catalogs.brand_product_tags.endpoint.SetProductTagsRPCAction
import com.faire.catalogs.product_templates.endpoint.CreateProductTemplateAction
import com.faire.catalogs.product_templates.endpoint.DeleteProductTemplateAction
import com.faire.catalogs.product_templates.endpoint.ListProductTemplatesAction
import com.faire.catalogs.product_templates.endpoint.UpdateProductTemplateAction
import com.faire.catalogs.products.actions.fulfillment.FulfillmentActionsModule
import com.faire.catalogs.products.actions.shop_integration.ShopIntegrationInternalActionsModule
import com.faire.catalogs.products.admin.endpoint.AdminProductInventoryInsightsAction
import com.faire.catalogs.products.admin.endpoint.AdminProductNameShorteningAction
import com.faire.catalogs.products.certifications.endpoint.BulkUSMCAProductCertificationAction
import com.faire.catalogs.products.endpoint.AdminDeleteAllBrandProductsAction
import com.faire.catalogs.products.endpoint.AdminRecomputeBrandInventorySignalsAction
import com.faire.catalogs.products.endpoint.BatchUpdateProductAction
import com.faire.catalogs.products.endpoint.BatchUpdateProductResultsAction
import com.faire.catalogs.products.endpoint.BulkDeleteProductsAction
import com.faire.catalogs.products.endpoint.BulkUpdateProductLifecycleStateAction
import com.faire.catalogs.products.endpoint.BulkUpdateProductsLifecycleStateRPCAction
import com.faire.catalogs.products.endpoint.CreateBrandProductAction
import com.faire.catalogs.products.endpoint.CreateProductRPCAction
import com.faire.catalogs.products.endpoint.DeleteProductAction
import com.faire.catalogs.products.endpoint.DeleteProductRPCAction
import com.faire.catalogs.products.endpoint.DismissSwatchPromotionBannerAction
import com.faire.catalogs.products.endpoint.FindEligibleProductAction
import com.faire.catalogs.products.endpoint.GetBrandPreorderSyncClassifiedOptionsAction
import com.faire.catalogs.products.endpoint.GetBrandPreorderSyncClassifiedOptionsCountAction
import com.faire.catalogs.products.endpoint.GetBrandProductAction
import com.faire.catalogs.products.endpoint.GetBrandProductForEditorAction
import com.faire.catalogs.products.endpoint.GetBrandProductsAction
import com.faire.catalogs.products.endpoint.GetBrandRecentlyAddedDraftProductsAction
import com.faire.catalogs.products.endpoint.GetBrandRecentlyAddedDraftProductsCountAction
import com.faire.catalogs.products.endpoint.GetProductCertificationsAction
import com.faire.catalogs.products.endpoint.GetProductOptionsLocalizedDataAction
import com.faire.catalogs.products.endpoint.GetProductPreviewAction
import com.faire.catalogs.products.endpoint.GetProductVariationLocalizedDataAction
import com.faire.catalogs.products.endpoint.GetProductsBatchAction
import com.faire.catalogs.products.endpoint.GetSelectedProductTokensAction
import com.faire.catalogs.products.endpoint.InternalFetchEntityEventPayloadAction
import com.faire.catalogs.products.endpoint.InternalGetOwningBrandsAction
import com.faire.catalogs.products.endpoint.InternalGetPotentiallyDeletedProductOptionAction
import com.faire.catalogs.products.endpoint.InternalSearchEligibleProductsAction
import com.faire.catalogs.products.endpoint.ListProductsAction
import com.faire.catalogs.products.endpoint.ListProductsExceedingOrderMinimumRPCAction
import com.faire.catalogs.products.endpoint.PatchProductVariantOptionSetsRPCAction
import com.faire.catalogs.products.endpoint.PermanentFindEligibleProductAction
import com.faire.catalogs.products.endpoint.RemoveProductImageRpcAction
import com.faire.catalogs.products.endpoint.ReplaceProductCertificationsAction
import com.faire.catalogs.products.endpoint.SearchEligibleProductsAction
import com.faire.catalogs.products.endpoint.UpdateBrandProductAction
import com.faire.catalogs.products.endpoint.UpdateNonReturnabilityAction
import com.faire.catalogs.products.endpoint.UpdateProductRPCAction
import com.faire.catalogs.products.endpoint.UpdateTariffInformationAction
import com.faire.catalogs.products.geo_restrictions.endpoint.GetProductGeoRestrictionsAction
import com.faire.catalogs.products.geo_restrictions.endpoint.GetProductGeoRestrictionsBatchAction
import com.faire.catalogs.products.geo_restrictions.endpoint.SetProductGeoRestrictionsRPCAction
import com.faire.catalogs.products.geo_restrictions.endpoint.UpdateProductGeoRestrictionsAction
import com.faire.catalogs.products.lead_time.actions.LeadTimeActionsModule
import com.faire.catalogs.products.prepacks.endpoint.GetPrepacksAction
import com.faire.catalogs.products.prepacks.endpoint.GetProductPrepackSettingsAction
import com.faire.catalogs.products.prepacks.endpoint.UpsertProductPrepackSettingsAction
import com.faire.catalogs.products.tax.actions.TaxCodeActionsModule
import com.faire.catalogs.taxes.endpoint.ClearProductTaxProfileAction
import com.faire.catalogs.taxes.endpoint.UpdateProductTaxProfileAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object ProductActionsModule : KAbstractModule() {
    override fun configure() {
        install(FulfillmentActionsModule)
        install(LeadTimeActionsModule)
        install(ShopIntegrationInternalActionsModule)
        install(TaxCodeActionsModule)

        install(WebActionModule.create<AdminProductInventoryInsightsAction>())
        install(WebActionModule.create<AdminProductNameShorteningAction>())
        install(WebActionModule.create<BulkDeleteProductsAction>())
        install(WebActionModule.create<BulkUpdateProductLifecycleStateAction>())
        install(WebActionModule.create<CreateBrandProductAction>())
        install(WebActionModule.create<AdminDeleteAllBrandProductsAction>())
        install(WebActionModule.create<AdminRecomputeBrandInventorySignalsAction>())
        install(WebActionModule.create<DeleteProductAction>())
        install(WebActionModule.create<DismissSwatchPromotionBannerAction>())
        install(WebActionModule.create<FindEligibleProductAction>())
        install(WebActionModule.create<PermanentFindEligibleProductAction>())
        install(WebActionModule.create<GetBrandProductAction>())
        install(WebActionModule.create<GetBrandProductForEditorAction>())
        install(WebActionModule.create<GetBrandPreorderSyncClassifiedOptionsAction>())
        install(WebActionModule.create<GetBrandPreorderSyncClassifiedOptionsCountAction>())
        install(WebActionModule.create<GetBrandProductsAction>())
        install(WebActionModule.create<GetSelectedProductTokensAction>())
        install(WebActionModule.create<GetBrandRecentlyAddedDraftProductsAction>())
        install(WebActionModule.create<GetBrandRecentlyAddedDraftProductsCountAction>())
        install(WebActionModule.create<GetPrepacksAction>())
        install(WebActionModule.create<GetProductPrepackSettingsAction>())
        install(WebActionModule.create<UpsertProductPrepackSettingsAction>())
        install(WebActionModule.create<GetProductGeoRestrictionsAction>())
        install(WebActionModule.create<GetProductGeoRestrictionsBatchAction>())
        install(WebActionModule.create<UpdateProductGeoRestrictionsAction>())
        install(WebActionModule.create<GetProductOptionsLocalizedDataAction>())
        install(WebActionModule.create<GetProductVariationLocalizedDataAction>())
        install(WebActionModule.create<GetProductsBatchAction>())
        install(WebActionModule.create<InternalGetOwningBrandsAction>())
        install(WebActionModule.create<InternalSearchEligibleProductsAction>())
        install(WebActionModule.create<ListProductsAction>())
        install(WebActionModule.create<ListProductsExceedingOrderMinimumRPCAction>())
        install(WebActionModule.create<SearchEligibleProductsAction>())
        install(WebActionModule.create<UpdateBrandProductAction>())
        install(WebActionModule.create<UpdateNonReturnabilityAction>())
        install(WebActionModule.create<CreateProductRPCAction>())
        install(WebActionModule.create<DeleteProductRPCAction>())
        install(WebActionModule.create<RemoveProductImageRpcAction>())
        install(WebActionModule.create<UpdateProductRPCAction>())
        install(WebActionModule.create<GetAllBrandProductTagsAction>())
        install(WebActionModule.create<GetAssociatedBrandProductTagsAction>())
        install(WebActionModule.create<CreateBrandProductTagAction>())
        install(WebActionModule.create<DeleteBrandProductTagAssociationAction>())
        install(WebActionModule.create<UpdateTariffInformationAction>())
        install(WebActionModule.create<BulkUpdateProductsLifecycleStateRPCAction>())
        install(WebActionModule.create<BatchUpdateProductAction>())
        install(WebActionModule.create<BatchUpdateProductResultsAction>())
        install(WebActionModule.create<PatchProductVariantOptionSetsRPCAction>())
        install(WebActionModule.create<GetBrandProductTagsForProductsAction>())
        install(WebActionModule.create<SetProductTagsRPCAction>())
        install(WebActionModule.create<SetProductGeoRestrictionsRPCAction>())
        install(WebActionModule.create<InternalGetPotentiallyDeletedProductOptionAction>())
        install(WebActionModule.create<InternalFetchEntityEventPayloadAction>())
        install(WebActionModule.create<UpdateProductTaxProfileAction>())
        install(WebActionModule.create<ClearProductTaxProfileAction>())
        install(WebActionModule.create<GetProductCertificationsAction>())
        install(WebActionModule.create<ReplaceProductCertificationsAction>())
        install(WebActionModule.create<BulkUSMCAProductCertificationAction>())
        install(WebActionModule.create<GetProductPreviewAction>())
        install(WebActionModule.create<CreateProductTemplateAction>())
        install(WebActionModule.create<UpdateProductTemplateAction>())
        install(WebActionModule.create<DeleteProductTemplateAction>())
        install(WebActionModule.create<ListProductTemplatesAction>())
    }
}
