package com.faire.backfila.client.internal

internal object BackfillNameResolver {
    fun resolve(
        previousNamesByRegisteredName: Map<String, Set<String>>,
        requestedName: String,
    ): String? {
        if (requestedName in previousNamesByRegisteredName.keys) {
            return null
        }

        return previousNamesByRegisteredName
            .filterValues { requestedName in it }
            .keys
            .singleOrNull()
    }
}
