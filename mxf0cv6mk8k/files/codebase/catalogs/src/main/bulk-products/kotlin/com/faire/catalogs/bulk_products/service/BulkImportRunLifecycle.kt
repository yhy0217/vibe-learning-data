package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT

internal object BulkImportRunLifecycle {
    fun isRevalidatableBulkUploaderDryRun(importType: ImportType, resolvedMode: Mode): Boolean {
        return importType == BULK_UPLOADER && resolvedMode != COMMIT
    }
}
