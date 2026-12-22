package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.filterToSet
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandLocale
import com.faire.shop_integration.link.brand.preorder_sync.date.ShopifyPreorderDateResolver
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The preorder options among those about to be created. [draftForReviewPosProductOptionIds] is the subset flagged for
 * review: they get preorder fields but must start as drafts, as the whole product when it is new and as the option
 * itself when it is added to a live product.
 */
internal data class PreorderOptionsToCreate(
    val preorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
    val draftForReviewPosProductOptionIds: Set<Id<DbPosProductOption>>,
    val optionFieldsByPosProductOptionId: Map<Id<DbPosProductOption>, PreorderOptionFields>,
) {
    val createAsDraft: Boolean
        get() = draftForReviewPosProductOptionIds.isNotEmpty() ||
            optionFieldsByPosProductOptionId.values.any { it.expectedShipDate == null }

    /** The preorder options created with preorder fields. */
    val appliedPosProductOptionIds: Set<Id<DbPosProductOption>>
        get() = optionFieldsByPosProductOptionId.keys

    fun optionFieldsFor(posProductOptionId: Id<DbPosProductOption>): PreorderOptionFields? {
        return optionFieldsByPosProductOptionId[posProductOptionId]
    }
}

/**
 * Classifies a Shopify product's variants and resolves the preorder fields for the Faire options about to be created
 * from them, whether the Faire product is being created or the options are added to an existing one.
 */
@Singleton
internal class ShopifyPreorderCreateFieldsService @Inject constructor(
    private val enabledPreorderSyncSettingFinder: EnabledPreorderSyncSettingFinder,
    private val classificationService: ShopifyPreorderClassificationService,
    private val signalFieldsBuilder: PreorderSignalFieldsBuilder,
    private val dateResolver: ShopifyPreorderDateResolver,
) {
    /**
     * Returns null when preorder sync does not run for the brand; see [EnabledPreorderSyncSettingFinder].
     */
    fun resolve(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        dbPosProduct: DbPosProduct,
        posProductOptionIdsToCreate: Collection<Id<DbPosProductOption>>,
    ): PreorderOptionsToCreate? {
        val dbPreorderSyncSetting = enabledPreorderSyncSettingFinder.findEnabledSetting(session, dbBrandLink) ?: return null
        val signalFields = signalFieldsBuilder.build(session, dbPosProduct)
        val classification = classificationService.classifyPosProductOptions(
            keywordsBySignalSource = PreorderSignalSourceKeywordsLoader.load(session, dbPreorderSyncSetting.id),
            signalFields = signalFields,
            sellingPlanMatchHandling = dbPreorderSyncSetting.sellingPlanMatchHandling,
        )
        val preorderPosProductOptionIdsToCreate = posProductOptionIdsToCreate
            .filterToSet { it in classification.preorderPosProductOptionIds }
        val optionFields = if (preorderPosProductOptionIdsToCreate.isEmpty()) {
            mapOf()
        } else {
            val preorderDateSettings = PreorderDateSettings.read(session, dbBrandLink.id) ?: return null
            resolveOptionFields(
                brandToken = dbBrandLink.faire_brand.token,
                posProductId = dbPosProduct.id,
                signalFields = signalFields,
                preorderPosProductOptionIdsToCreate = preorderPosProductOptionIdsToCreate,
                preorderDateSettings = preorderDateSettings,
                brandLocale = ShopifyBrandLocaleResolver.resolve(
                    brandCountryCode = dbBrandLink.faire_brand.shippingAddress?.country_code,
                    shopLocale = dbBrandLink.pos_link.shopLocale,
                ),
            )
        }
        return PreorderOptionsToCreate(
            preorderPosProductOptionIds = preorderPosProductOptionIdsToCreate,
            draftForReviewPosProductOptionIds = preorderPosProductOptionIdsToCreate
                .filterToSet { it in classification.reviewOnlyPosProductOptionIds && it in optionFields },
            optionFieldsByPosProductOptionId = optionFields,
        )
    }

    private fun resolveOptionFields(
        brandToken: Token<BRAND>,
        posProductId: Id<DbPosProduct>,
        signalFields: ProductPreorderSignalFields,
        preorderPosProductOptionIdsToCreate: Set<Id<DbPosProductOption>>,
        preorderDateSettings: PreorderDateSettings,
        brandLocale: BrandLocale,
    ): Map<Id<DbPosProductOption>, PreorderOptionFields> {
        val resolverInput = PreorderDateResolverInputBuilder.buildFromNewProductOptions(
            signalFields = signalFields,
            preorderPosProductOptionIds = preorderPosProductOptionIdsToCreate,
            preorderDateSettings = preorderDateSettings,
            brandLocale = brandLocale,
        )
        val resolutions = dateResolver.resolve(resolverInput)
        PreorderDateResolutionLogger.logEach(
            resolutions = resolutions,
            brandToken = brandToken,
            productDetails = mapOf("posProductId" to posProductId.toString()),
        )
        return resolutions
            .mapNotNull { resolution ->
                PreorderOptionFields.fromPreorderDateResolution(resolution)?.let { resolution.posProductOptionId to it }
            }
            .toMap()
    }
}
