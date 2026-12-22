package com.faire.shipments.addresses.data

data class ValidatedAddresses(
    val fromAddress: ExpandedAddress,
    val toAddress: ExpandedAddress,
)
