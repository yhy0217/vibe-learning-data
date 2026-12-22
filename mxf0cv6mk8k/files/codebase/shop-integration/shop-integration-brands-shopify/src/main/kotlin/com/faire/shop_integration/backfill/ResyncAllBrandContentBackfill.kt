package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushAllContentJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushScopedContentJob
import com.faire.shop_integration.faire.brand.sync.content_sync.isImageContentSyncEnabled
import com.faire.shop_integration.faire.brand.sync.content_sync.isTextContentSyncEnabled
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState.LINKED
import com.faire.shop_integration.link.brand.DbBrandLinkTable
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions.eq
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.shop_integration.PosLink.PosLinkState.LINKED as POS_LINKED

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
@NeverNotify
internal class ResyncAllBrandContentBackfill @Inject constructor(
    private val jobPublisher: JobPublisher,
) : YawnParameterizedBackfill<DbBrandLink, ResyncAllBrandContentBackfill.Params>() {

    data class Params(
        @Description("The brand token whose Shopify brand link content should be re-synced.")
        val brandToken: String,
        @Description("When true, re-sync only images for each brand link.")
        val pushImagesOnly: Boolean = false,
        @Description("Optional comma-separated content sync fields to re-sync, for example NAME. Blank re-syncs every enabled field.")
        val fields: String? = null,
    )

    override fun validate(config: BaseBackfillConfig<Params>): CreateBackfillConfig {
        val fields = ContentSyncFieldsParser.parseContentSyncFields(config.parameters.fields)
        require(fields == null || !config.parameters.pushImagesOnly) {
            "fields cannot be combined with pushImagesOnly"
        }
        return CreateBackfillConfig()
    }

    override fun backfill(session: WriteSession, entity: DbBrandLink, config: BackfillConfig<Params>) {
        if (!entity.isImageContentSyncEnabled() && !entity.isTextContentSyncEnabled()) {
            return
        }

        if (config.dryRun) {
            return
        }

        val fields = ContentSyncFieldsParser.parseContentSyncFields(config.parameters.fields)
        if (fields == null) {
            jobPublisher.publish(
                FaireProductPushAllContentJob(
                    brandLinkToken = entity.token,
                    pushImagesOnly = config.parameters.pushImagesOnly,
                ),
            )
        } else {
            jobPublisher.publish(
                FaireProductPushScopedContentJob(
                    brandLinkToken = entity.token,
                    fields = fields,
                ),
            )
        }
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbBrandLink, *> {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            val posLinks = join(brandLinks.pos_link)
            addEq(faireBrands.token, config.parameters.brandToken.toToken<BRAND>())
            addEq(brandLinks.linkState, LINKED)
            addEq(posLinks.linkState, POS_LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, SHOPIFY_SALES_CHANNEL_BRAND)
            // Master gates all content sync, so master-off links can never publish -- filter them out here
            // rather than scanning them only for [backfill] to skip them.
            addEq(brandLinks.contentSyncMasterEnabled, true)
            if (config.parameters.pushImagesOnly) {
                addEq(brandLinks.pushImages, true)
            } else {
                addOr(
                    eq(brandLinks.pushImages, true),
                    eq(brandLinks.pushNames, true),
                    eq(brandLinks.pushDescriptions, true),
                    eq(brandLinks.pushSku, true),
                    eq(brandLinks.pushUpc, true),
                    eq(brandLinks.pushHarmonizedSystemCode, true),
                    eq(brandLinks.pushWeight, true),
                    eq(brandLinks.pushCountryOfOrigin, true),
                )
            }
        }
    }
}
