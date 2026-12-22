package com.faire.catalogs.bulk_products.export_column_templates.service

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_SHELF_LIFE_BULK_COLUMN_261021
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHELF_LIFE_V2
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.filterNotNullToSet
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Brand.PrimaryCategory
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val SHELF_LIFE_PRIMARY_CATEGORIES = setOf(PrimaryCategory.FOOD_DRINK, PrimaryCategory.PETS)

/**
 * Decides whether a brand's bulk upload template and product export include the Shelf life column.
 *
 * The brand needs [ENABLE_SHELF_LIFE_BULK_COLUMN_261021] on, and either a product whose taxonomy type supports
 * Shelf life, or Food & Drink or Pets as its primary category. The category covers brands with no products yet.
 */
@Singleton
internal class ShelfLifeColumnGate @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val attributeTokenLookupProvider: AttributeColumnIdentifierToAttributeTokenLookupProvider,
) {
    /**
     * [exportTaxonomyTypes] is set when the export is limited to some product types. Then only those types count.
     */
    fun isEnabled(brandToken: Token<BRAND>, exportTaxonomyTypes: Set<Token<TAXONOMY_TYPE>>?): Boolean {
        if (!settings.get(brandToken, ENABLE_SHELF_LIFE_BULK_COLUMN_261021)) {
            return false
        }
        val shelfLifeAttributeToken = attributeTokenLookupProvider.getMapping()[SHELF_LIFE_V2] ?: return false

        if (!exportTaxonomyTypes.isNullOrEmpty()) {
            return anyTypeSupports(exportTaxonomyTypes, shelfLifeAttributeToken)
        }

        val (primaryCategory, brandTaxonomyTypes) = transactor.callReplicaReadOnly { session ->
            val primaryCategory = session.getByToken(DbCatalogBrand::class, brandToken)?.primaryCategory
            val taxonomyTypes = session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
                addEq(products.brandToken, brandToken)
                addNotEq(products.states.lifecycleState, SOFT_DELETED)
                addIsNotNull(products.taxonomyTypeToken)
                project(products.taxonomyTypeToken)
            }.distinct().list().filterNotNullToSet()
            primaryCategory to taxonomyTypes
        }

        return primaryCategory in SHELF_LIFE_PRIMARY_CATEGORIES ||
            anyTypeSupports(brandTaxonomyTypes, shelfLifeAttributeToken)
    }

    private fun anyTypeSupports(
        taxonomyTypes: Set<Token<TAXONOMY_TYPE>>,
        attributeToken: Token<TAXONOMY_ATTRIBUTE>,
    ): Boolean {
        if (taxonomyTypes.isEmpty()) {
            return false
        }
        return taxonomyLoader.getAllBrandSourcedAttributesAndValuesForTypes(taxonomyTypes)
            .values
            .flatten()
            .any { it.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() == attributeToken }
    }
}
