package com.faire.catalogs.bulk_products.service

private const val BATCH_OPERATION_ITEM_TOKEN_MAX_LENGTH = 128

// Warning: this is passed in as a parameter to ProductGroupImportJob. Ensure changes are backwards compatible
internal data class ChunkMetadata(
    val chunkKey: String?,
    val rowNumbers: List<Int>,
) {
    fun getKeyForBatchOperationItem(): String {
        val rowNumberSuffix = ":${rowNumbers.first()}"
        val uncappedKey = "$chunkKey$rowNumberSuffix"
        if (uncappedKey.length <= BATCH_OPERATION_ITEM_TOKEN_MAX_LENGTH) {
            return uncappedKey
        }

        val cappedChunkKey = chunkKey.orEmpty()
            .takeWithoutSplittingSurrogatePair(BATCH_OPERATION_ITEM_TOKEN_MAX_LENGTH - rowNumberSuffix.length)
        return "$cappedChunkKey$rowNumberSuffix"
    }
}

private fun String.takeWithoutSplittingSurrogatePair(maxLength: Int): String {
    val prefix = take(maxLength)
    return if (prefix.lastOrNull()?.isHighSurrogate() == true) prefix.dropLast(1) else prefix
}
