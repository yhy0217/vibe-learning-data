package com.faire.pdp

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.settings.DiscoveryAppHoldoutSetting.DISCOVERY_APP_HOLDOUT_260915
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingHashOverride
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingIdentifierType.RetailerTokenInSession
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_ANDROID
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_IOS
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.RETAILER_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.SESSION_RECORDING_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object PdpSetting : ObjectSettingsCollectionDefinition(ProductArea.PRODUCT_PAGE) {
    val PRODUCT_PAGE_RESPONSE_PRODUCER_GRAPH_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "The size of the thread pool used by ProductPageResponseProducerGraph.",
        defaultValue = 32,
    )

    val REMOVE_PDP_PRODUCT_FROM_LQ_IMAGE_WIRE_FILTERING_260106: FeatureToggleSetting<Boolean, SessionData> by featureToggle(
        identifierType = SettingIdentifierType.SessionToken,
        docs = "Remove products from wire filtering on PDP requests, use decorator pattern instead",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-06-19",
    )

    val ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Gates the PDP logic that filters out individual product options from unpublished prepacks
            based on the product's enableOpenSizingForUnpublishedPrePacks setting.
            Design doc: https://www.notion.so/faire/Give-brands-the-option-to-switch-to-open-sizing-for-unpublished-prepacks-V2-3182efb5c25a80ceb8cbe5430d5fb514
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-06-10",
    )

    val VERIFIED_PRICE_BADGE_XP_260601: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Gates the Verified MSRP badge on the PDP for logged-in US (USD) retailers.
        Treatment shows the badge for product options confirmed at price parity with the brand's DTC channel.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-15",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS: ConfigurationSetting<List<String>, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Taxonomy attributes that the PDP Materials section sources values from.
        Managed as a setting (rather than hardcoded) so we can adjust the set without a code change.
        See https://www.notion.so/faire/Surfacing-Attributes-as-Filters-Meeting-Notes-30b2efb5c25a802ea617e48f3d562b3d
        """.trimIndent(),
        defaultValue = listOf(),
        defaultTestValue = listOf(),
    )

    val FABRIC_TAXONOMY_ATTRIBUTE_SLUGS: ConfigurationSetting<List<String>, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Brand-provided fabric taxonomy attributes that the PDP Materials section folds in (e.g. a "100% silk"
        value). Fabric renders independently of the structured material attributes
        (MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS), so it is not suppressed when an LQ-generated material value is
        present. The LQ-generated fabric value (LQ_PDP_FABRIC_ATTRIBUTE_SLUG) is preferred over these when
        present. The Details section excludes these so they are not duplicated. Empty list disables them.
        """.trimIndent(),
        defaultValue = listOf(),
        defaultTestValue = listOf(),
    )

    val LQ_PDP_FABRIC_ATTRIBUTE_SLUG: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Slug of the LQ-generated fabric attribute (ta-lq-fabric). The PDP Materials section folds this value
        in (preferred over the brand fabric attributes, FABRIC_TAXONOMY_ATTRIBUTE_SLUGS), and the Details
        section excludes it so it is not duplicated. Empty string disables it.
        See https://www.notion.so/faire/PDP-Layout-XP-LQ-Attributes-Eng-Alignment-Doc-35e2efb5c25a807d85ede4cc81981326
        """.trimIndent(),
        defaultValue = "",
        defaultTestValue = "",
    )

    val LQ_PDP_MATERIAL_ATTRIBUTE_SLUG: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Slug of the LQ-generated material attribute (ta-lq-material). When the product carries a non-empty
        value for this attribute, the PDP Materials section renders that value and skips the structured
        material attributes (MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS). Empty string leaves LQ fallback disabled.
        """.trimIndent(),
        defaultValue = "",
        defaultTestValue = "",
    )

    val LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Slug of the LQ-generated dimensions attribute (ta-lq-dimensions). When the product carries a
        non-empty value for this attribute, the PDP Dimensions & weight section renders it as a single
        product-level text subsection and skips the per-option structured dimensions from
        option.measurements. Empty string leaves LQ fallback disabled.
        """.trimIndent(),
        defaultValue = "",
        defaultTestValue = "",
    )

    val LQ_PDP_WEIGHT_ATTRIBUTE_SLUG: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Slug of the LQ-generated weight attribute (ta-lq-weight). When the product carries a non-empty
        value for this attribute, the PDP Dimensions & weight section renders it as a single product-level
        text subsection and skips the per-option structured weight from option.measurements. Empty string
        leaves LQ fallback disabled.
        """.trimIndent(),
        defaultValue = "",
        defaultTestValue = "",
    )

    val HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        When on, the PDP Details section drops LQ-generated "Material" and "Fabric" metafields for products that
        carry a value for any attribute the Materials section renders (MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS,
        FABRIC_TAXONOMY_ATTRIBUTE_SLUGS, LQ_PDP_MATERIAL_ATTRIBUTE_SLUG, LQ_PDP_FABRIC_ATTRIBUTE_SLUG). Metafields
        are never refreshed after import and brands cannot edit them, so a stale one can contradict the Materials
        section (e.g. "Gold Vermeil" on a gold-coated brass piece, FD-359102).
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-20",
    )

    val PDP_DESCRIPTION_PREVIEW_LINE_COUNT: ConfigurationSetting<Int, SessionData> by configuration(
        identifierType = SettingIdentifierType.SessionToken,
        docs = """
        Number of lines of the product description to show in the preview (accordion-closed) state
        on PDP before the "show more" affordance. Configurable per client platform via segment
        criteria so the value can diverge across web, iOS, and Android without a code change.
        Epic: https://fairewholesale.atlassian.net/browse/FD-336885
        """.trimIndent(),
        defaultValue = 3,
    )

    val QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Experiment for quick-add-previous-quantities-variants, which pre-fills previously ordered
        quantities for a product's variants in the PDP quick add flow.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-15",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID, SESSION_RECORDING_WEB),
    )

    val QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = """
        Gates order-history and POS on-hand data loads for the previously-ordered suggested orders
        section on PDP. Rolled out ahead of QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715 so latency
        and errors can be observed before experiment assignment. When off, data producers short-circuit
        and the section stays absent.
        Design doc: https://www.notion.so/faire/BE-Quick-Add-Previously-Ordered-Variants-3a02efb5c25a80728c34c7e15a38bca7
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-15",
        recordAccessInActionMetadata = true,
    )

    val QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Maximum number of distinct past brand orders to load and suggest in the previously-ordered
        section on PDP (after dedupe of identical option-sets). Order-history producers fetch twice
        this number so the cap can still be met after duplicates are dropped. Readable by
        order-history and suggested-orders producers.
        Design doc: https://www.notion.so/faire/BE-Quick-Add-Previously-Ordered-Variants-3a02efb5c25a80728c34c7e15a38bca7
        """.trimIndent(),
        defaultValue = 5,
        defaultTestValue = 5,
    )

    val DISABLE_PDP_VERTICAL_IMAGE_261014: FeatureToggleSetting<Boolean, SessionData> by featureToggle(
        identifierType = SettingIdentifierType.SessionToken,
        docs = """
        Stops the PDP response from asking clients to render vertical imagery: when on, showVerticalImage is
        false and the product images are left at their original aspect ratio instead of being converted to 3x4.
        Mitigates an iOS image-optimizer bug that mis-sizes portrait images on the PDP; the client fix ships in
        the release after 26.40, so the audience for those versions is what gets turned on.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2026-12-31",
    )

    val MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Gates the 3:4 PDP image carousel for products the PDP response flags with visuals.show_vertical_image, in the
        mobile apps and on mobile web below tablet width. Clients assign the setting only for flagged products they
        render below tablet width, so only retailers viewing those products are assigned. The backend reads it
        without recording assignment to decide which crop it serves: 3x4 when on, 1x1 otherwise, and reports the
        decision in visuals.client_renders_vertical_image. Tablets in treatment on the apps render a square carousel
        but still get 3x4, because the backend can't see the size class. Tablet and desktop web always get 3x4 and
        are not assigned.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-02-19",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_IOS, RETAILER_ANDROID, RETAILER_WEB),
        hashOverride = SettingHashOverride.DifferentAcrossSameSetting("relaunch_261126"),
        subjectToHoldouts = setOf(DISCOVERY_APP_HOLDOUT_260915),
    )

    val PDP_VARIANT_ON_PDP_UPSELLS_261020: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Shows a product's most popular variants at their minimum order quantity in the PDP suggested
        orders section, for retailers who haven't ordered the product. Retailers are only assigned on
        PDPs where the upsell would show.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-20",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID, SESSION_RECORDING_WEB),
    )

    val VARIANT_UPSELLS_ON_PDP_DATA_LOADING_261020: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = """
        Gates variant upsell ranking loads from DynamoDB for the variant upsell suggested orders section
        on PDP. When off, the ranking producer short-circuits and the section stays absent.
        Design doc: https://www.notion.so/faire/Variant-Upsells-on-PDP-3fa2efb5c25a8004a9d1c9bdbb66f3ae
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-20",
        recordAccessInActionMetadata = true,
    )

    val PDP_EXCLUSIVITY_SHIPPING_ROW_261022: FeatureToggleSetting<Boolean, RetailerSessionData> by featureToggle(
        identifierType = RetailerTokenInSession,
        docs = """
        Gates the exclusivity row in ATF Shipping & policies (`pdpShippingInformation`). Off keeps the
        current ATF-on surface (header tag if AVAILABLE, no full-copy row, no exclusivity banner) and
        keeps the native ATF-off beige EXCLUSIVITY_PROMO_BANNER. On emits the exclusivity shipping row
        and hides that native ATF-off banner. Enable per iOS/Android retailer app version after those
        clients can deep-link the row; web uses the same setting with no app-version constraint.
        The row can only render when PDP_INFO_HIERARCHY_REDESIGN_ATF_260810 is on, because
        PdpShippingInformationProducer returns null otherwise. ATF-off web keeps the legacy
        infoTexts bullet.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-22",
        exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
    )

    val PDP_STAGED_PRODUCT_VIDEO_XP_261113: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = RetailerTokenInSession,
        docs = """
        Backend-only retailer experiment for showing newly imported Shopify product videos that land
        as STAGED on the PDP. Treatment retailers see the batch's STAGED videos appended to published
        ones; control retailers see published videos only. Clients never read this setting — the PDP
        producer evaluates it and returns the video list. Assignment is recorded for a logged-in retailer on a PDP
        view only when PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID is set and the product has a STAGED
        video in that batch, in both arms.
        Design doc: https://www.notion.so/faire/4162efb5c25a817dbcc8fba029d61d42
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-05-13",
        recordAccessInActionMetadata = true,
    )

    val PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        The ProductVideo import_batch_id whose STAGED videos PDP_STAGED_PRODUCT_VIDEO_XP_261113 shows to
        treatment retailers. Empty string disables the experiment, so no assignment is recorded and no STAGED
        video is read or shown.
        """.trimIndent(),
        defaultValue = "",
        defaultTestValue = "",
    )
}
