package com.faire.carts.persistence

internal object CrdbConstants {
    const val IN_CLAUSE_CHUNK_SIZE = 2000
    const val READ_BATCH_SIZE = 1000 // TODO(orkhan.mammedov): Do we have this issue in CRDB as well?
}
