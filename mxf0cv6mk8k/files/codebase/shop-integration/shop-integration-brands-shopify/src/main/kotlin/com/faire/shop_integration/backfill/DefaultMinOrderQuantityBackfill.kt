package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116
import com.faire.shop_integration.backfill.DefaultMinOrderQuantityBackfillMetric.Outcome
import com.faire.shop_integration.faire.brand.catalog.ImportQuantityLimits
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkTable
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
@NotifyAfter("2026-12-17")
internal class DefaultMinOrderQuantityBackfill @Inject constructor(
    private val settings: Settings,
) : YawnParameterizedBackfill<DbBrandLink, DefaultMinOrderQuantityBackfill.Params>() {

    data class Params(
        @Description(
            "Optional comma-separated brand tokens to limit the backfill to those brands' links. Blank covers every " +
                "brand link.",
        )
        val brandTokens: String? = null,
    )

    override fun backfill(session: WriteSession, entity: DbBrandLink, config: BackfillConfig<Params>) {
        val targetMinOrderQuantity = minOf(entity.defaultCaseSize, ImportQuantityLimits.MAX_UNITS)
        val outcome = when {
            settings.get(entity.faire_brand.token, ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116) -> Outcome.SKIPPED_TOGGLE_ON
            entity.defaultMinOrderQuantity == targetMinOrderQuantity -> Outcome.SKIPPED_ALREADY_MATCHING
            else -> Outcome.UPDATED
        }
        if (outcome == Outcome.UPDATED && !config.dryRun) {
            entity.defaultMinOrderQuantity = targetMinOrderQuantity
            session.update(entity)
        }
        DefaultMinOrderQuantityBackfillMetric.increment(outcome, config.dryRun)
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbBrandLink, *> {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val brandTokens = config.parameters.brandTokens.orEmpty()
                .split(',')
                .mapNotNull { brandToken -> brandToken.trim().takeIf { it.isNotEmpty() }?.toToken<BRAND>() }
            if (brandTokens.isNotEmpty()) {
                val faireBrands = join(brandLinks.faire_brand)
                addIn(faireBrands.token, brandTokens)
            }
        }
    }
}
