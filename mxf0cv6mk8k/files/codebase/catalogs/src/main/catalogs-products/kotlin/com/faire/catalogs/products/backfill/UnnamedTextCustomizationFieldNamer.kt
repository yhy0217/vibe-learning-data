package com.faire.catalogs.products.backfill

import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.products.ProductCustomizationDefaults
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class UnnamedTextCustomizationFieldNamer @Inject internal constructor(
    private val customizationAuthoringLocaleResolver: CustomizationAuthoringLocaleResolver,
    private val stringTranslator: StringTranslator,
) {
    fun nameField(session: WriteSession, dbCustomization: DbCatalogProductCustomization, dryRun: Boolean) {
        if (dbCustomization.type != CustomizationType.TEXT || dbCustomization.fieldName != null) return
        val naming = resolveNaming(session, dbCustomization)
        logger.info(
            "${if (dryRun) "Would set" else "Setting"} " +
                "${if (naming.fromInstructions) "field name from instructions" else "default field name"} " +
                "\"${naming.fieldName}\" (${naming.localeKey}) on customization ${dbCustomization.token.id} " +
                "of product ${dbCustomization.productToken.id}",
        )
        if (dryRun) return
        applyNaming(session, dbCustomization, naming)
        session.update(dbCustomization)
    }

    fun resolveNaming(session: WriteSession, dbCustomization: DbCatalogProductCustomization): TextFieldNaming {
        val localeKey = customizationAuthoringLocaleResolver.resolve(
            customizationToken = dbCustomization.token,
            brandToken = dbCustomization.brandToken,
            originalLocaleKey = dbCustomization.getOriginalLocaleKey(),
        )
        val instructions = dbCustomization.instructions
        val fromInstructions = ProductCustomizationsV2Converter.usesInstructionsAsFieldName(instructions)
        val fieldName = if (fromInstructions) {
            instructions
        } else {
            stringTranslator.get(localeKey, ProductCustomizationDefaults.DEFAULT_FIELD_NAME_STRING_KEY)
        }
        return TextFieldNaming(fieldName = fieldName, fromInstructions = fromInstructions, localeKey = localeKey)
    }

    fun applyNaming(session: WriteSession, dbCustomization: DbCatalogProductCustomization, naming: TextFieldNaming) {
        dbCustomization.setFieldName(session, naming.fieldName, naming.localeKey)
        if (naming.fromInstructions) {
            dbCustomization.setInstructions(session, "", naming.localeKey)
        }
    }

    data class TextFieldNaming(
        val fieldName: String,
        val fromInstructions: Boolean,
        val localeKey: LocaleKey,
    )
}
