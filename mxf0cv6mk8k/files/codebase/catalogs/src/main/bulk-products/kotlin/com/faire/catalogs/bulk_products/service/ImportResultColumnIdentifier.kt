package com.faire.catalogs.bulk_products.service

/**
 * Identifiers for the import result columns appended to a downloaded upload file. Re-uploads ignore each of them
 * when it appears once, to the right of every product column.
 */
enum class ImportResultColumnIdentifier(val value: String) {
    RESULT("faire_import_result"),
    ISSUES("faire_import_issues"),
    ISSUE_CODES("faire_import_issue_codes"),
    ;

    companion object {
        fun isReserved(identifier: String): Boolean = entries.any { it.value == identifier }
    }
}
