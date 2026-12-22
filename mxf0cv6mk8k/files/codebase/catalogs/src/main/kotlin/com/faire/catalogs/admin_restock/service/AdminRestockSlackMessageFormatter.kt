package com.faire.catalogs.admin_restock.service

/**
 * Pure formatter for the Slack DM sent to an admin when a product option they subscribed to restocks.
 * Output uses Slack mrkdwn; user-supplied names are escaped so they cannot inject links or mentions.
 */
internal object AdminRestockSlackMessageFormatter {
    data class WaitingRetailer(
        val name: String,
        val adminUrl: String,
    )

    data class RestockMessageInput(
        val brandName: String,
        val productName: String,
        val productOptionName: String,
        /** Units available to buy, or null when the brand does not track inventory for the option. */
        val restockedCount: Long?,
        val waitingRetailers: List<WaitingRetailer>,
    )

    fun format(input: RestockMessageInput): String {
        return buildList {
            add(":package: *Restocked:* ${escape(input.brandName)} - ${escape(input.productName)} (${escape(input.productOptionName)})")
            add(formatCount(input.restockedCount))
            add("")
            add("Retailers waiting for this item:")
            input.waitingRetailers.forEach { add("- ${formatRetailer(it)}") }
        }.joinToString(separator = "\n")
    }

    private fun formatCount(count: Long?): String {
        if (count == null) return "Back in stock (inventory not tracked)."
        val unit = if (count == 1L) "unit" else "units"
        return "$count $unit back in stock."
    }

    private fun formatRetailer(retailer: WaitingRetailer): String {
        return "<${retailer.adminUrl.replace(">", "%3E").replace("|", "%7C")}|${escape(retailer.name)}>"
    }

    private fun escape(text: String): String {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }
}
