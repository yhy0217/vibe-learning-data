package com.faire.catalogs.taxonomy.service

import com.faire.catalogs.taxonomy.jobs.ImportProductTaxonomyAttributeValueJob

/** Constants for the LQ DS [ImportProductTaxonomyAttributeValueJob] import path. */
internal object LqImportProductTaxonomyAttributeValue {
    /** DS pipeline sentinel when no attribute value could be inferred; must not be persisted. */
    const val NOT_FOUND_SENTINEL_VALUE = "NOT_FOUND"
}
