package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

internal enum class SyncStageKey(val title: String) {
    FAIRE_SIDE_TRIGGERS("Faire-side triggers"),
    MATCH_STATE("Match state"),
    VARIANT_IMPORT_SILENT_BLOCKS("Variant import: silent blocks"),
    VARIANT_IMPORT_BRAND_VISIBLE("Variant import: brand-visible pause"),
    VARIANT_ELIGIBILITY("Variant eligibility"),
    VARIANT_IMPORTER("Variant importer"),
    BULK_SELECTION("Bulk import: selection"),
    BULK_PRE_VALIDATION("Bulk import: stored validation"),
    BULK_CONVERSION("Bulk import: conversion"),
    BULK_FAIRE_VALIDATION("Bulk import: Faire validation"),
    BULK_MATCH_SAVE("Bulk import: match save"),
    AUTO_CREATION("Auto-creation"),
    RECENT_IMPORTS("Recent bulk imports"),
    INVENTORY_SETUP("Inventory sync: current setup"),
    PRICE_SETUP("Price sync: current setup"),
    PRICE_COMPARISON("Price sync: Faire price per option"),
    CONTENT_SYNC("Content sync"),
}
