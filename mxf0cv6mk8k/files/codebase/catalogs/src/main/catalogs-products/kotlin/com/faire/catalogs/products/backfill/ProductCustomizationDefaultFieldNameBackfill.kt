package com.faire.catalogs.products.backfill

import app.cash.backfila.client.Description
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.applyIfNotEmpty
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnSubQueryRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@NotifyAfter("2027-01-31")
internal class ProductCustomizationDefaultFieldNameBackfill @Inject internal constructor(
    private val unnamedTextCustomizationFieldNamer: UnnamedTextCustomizationFieldNamer,
) : YawnExposedEntityParametrizedBackfill<
    DbCatalogProduct,
    PRODUCT,
    ProductCustomizationDefaultFieldNameBackfill.Parameters,
    >() {

    data class Parameters(
        @Description("Comma-separated brand tokens to limit the run to; empty covers every brand")
        val brandTokens: String = "",
        @Description("Comma-separated product tokens to limit the run to, for a pilot; empty covers every product")
        val productTokens: String = "",
    )

    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val productTokensWithUnnamedTextFields = Yawn.createProjectedDetachedCriteria(
            DbCatalogProductCustomizationTable,
        ) { customizations ->
            addEq(customizations.type, CustomizationType.TEXT)
            addIsNull(customizations.fieldName)
            project(customizations.productToken)
        }.distinct()
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            add(YawnSubQueryRestrictions.`in`(products.token, productTokensWithUnnamedTextFields))
            applyIfNotEmpty(BackfillTokenParser.parse<BRAND>(parameters.brandTokens)) { addIn(products.brandToken, it) }
            applyIfNotEmpty(BackfillTokenParser.parse<PRODUCT>(parameters.productTokens)) { addIn(products.token, it) }
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        for (dbCustomization in entity.getCustomizationsIncludingInactive()) {
            unnamedTextCustomizationFieldNamer.nameField(session, dbCustomization, dryRun)
        }
    }
}
