package com.faire.layout

import com.faire.common.Slug
import com.faire.common.subList
import com.faire.product.ApparelAttributeSlugs
import com.faire.product.ApparelAttributes
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue

// ordered from highest to lowest priority
private val ATTRIBUTE_RANKING_LIST = listOf(
    Pair(ApparelAttributes.FIT, ApparelAttributes.PLUS_SIZE),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.CLASSIC),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.STREETWEAR),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.BOHEMIAN),
    Pair(ApparelAttributes.OCCASION, ApparelAttributes.EVERYDAY),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.CASUAL),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.OUTDOOR),
    Pair(ApparelAttributes.OCCASION, ApparelAttributes.FORMAL),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.ACTIVE),
    Pair(ApparelAttributes.FIT, ApparelAttributes.MISSY),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.ROMANTIC_WHIMSICAL),
    Pair(ApparelAttributes.OCCASION, ApparelAttributes.COCKTAIL),
    Pair(ApparelAttributes.FIT, ApparelAttributes.CONTEMPORARY),
    Pair(ApparelAttributes.OCCASION, ApparelAttributes.WORK),
    Pair(ApparelAttributes.OCCASION, ApparelAttributes.LOUNGEWEAR),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.RETRO_VINTAGE),
    Pair(ApparelAttributes.AESTHETIC, ApparelAttributes.WESTERN),
    Pair(ApparelAttributes.FIT, ApparelAttributes.UNISEX),
)

// ordered from highest to lowest priority
private val ATTRIBUTE_SLUG_RANKING_LIST = listOf(
    Pair(ApparelAttributeSlugs.FIT, ApparelAttributeSlugs.PLUS_SIZE_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.CLASSIC_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.STREETWEAR_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.BOHEMIAN_SLUG),
    Pair(ApparelAttributeSlugs.OCCASION, ApparelAttributeSlugs.EVERYDAY_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.CASUAL_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.OUTDOOR_SLUG),
    Pair(ApparelAttributeSlugs.OCCASION, ApparelAttributeSlugs.FORMAL_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.ACTIVE_SLUG),
    Pair(ApparelAttributeSlugs.FIT, ApparelAttributeSlugs.MISSY_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.ROMANTIC_WHIMSICAL_SLUG),
    Pair(ApparelAttributeSlugs.OCCASION, ApparelAttributeSlugs.COCKTAIL_SLUG),
    Pair(ApparelAttributeSlugs.FIT, ApparelAttributeSlugs.CONTEMPORARY_SLUG),
    Pair(ApparelAttributeSlugs.OCCASION, ApparelAttributeSlugs.WORK_SLUG),
    Pair(ApparelAttributeSlugs.OCCASION, ApparelAttributeSlugs.LOUNGEWEAR_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.RETRO_VINTAGE_SLUG),
    Pair(ApparelAttributeSlugs.AESTHETIC, ApparelAttributeSlugs.WESTERN_SLUG),
    Pair(ApparelAttributeSlugs.FIT, ApparelAttributeSlugs.UNISEX_SLUG),
)

/**
 * Provides the rank of a given attribute, with ordering based on the following google sheet:
 * https://docs.google.com/spreadsheets/d/1DdZCN3GWMZnhe34fDsANFL6EDdfdwp96nJ6F3VKlGIU/edit#gid=1314273899
 *
 * Will be modified to a dynamic map as a Fast-Follow
 *
 */
object ApparelAttributeRankingProvider {

    fun getRanking(attribute: String, attributeValue: String): Int? {
        if (!ATTRIBUTE_RANKING_LIST.contains(Pair(attribute, attributeValue))) return null
        return ATTRIBUTE_RANKING_LIST.size - ATTRIBUTE_RANKING_LIST.indexOf(Pair(attribute, attributeValue))
    }

    fun getRanking(attribute: Slug<TaxonomyAttribute>, attributeValue: Slug<TaxonomyAttributeValue>): Int? {
        if (!ATTRIBUTE_SLUG_RANKING_LIST.contains(Pair(attribute, attributeValue))) return null
        return ATTRIBUTE_SLUG_RANKING_LIST.size - ATTRIBUTE_SLUG_RANKING_LIST.indexOf(Pair(attribute, attributeValue))
    }

    fun getTopEightAttributes(): List<String> {
        val sortedAestheticAttributes = ATTRIBUTE_RANKING_LIST.filter { it.first == ApparelAttributes.AESTHETIC }
        val sortedOccasionAttributes = ATTRIBUTE_RANKING_LIST.filter { it.first == ApparelAttributes.OCCASION }

        val topThreeFromEachAttribute = sortedAestheticAttributes.subList(0, 3) + sortedOccasionAttributes.subList(0, 3)
        val randomSelectedAttributes = listOf(
            sortedAestheticAttributes.subList(3).random(),
            sortedOccasionAttributes.subList(3).random(),
        )

        return (topThreeFromEachAttribute + randomSelectedAttributes).map { "${it.first}:${it.second}" }.shuffled()
    }

    fun getTopEightAttributeSlugs(): List<Pair<Slug<TaxonomyAttribute>, Slug<TaxonomyAttributeValue>>> {
        val sortedAestheticAttributes = ATTRIBUTE_SLUG_RANKING_LIST.filter { it.first == ApparelAttributeSlugs.AESTHETIC }
        val sortedOccasionAttributes = ATTRIBUTE_SLUG_RANKING_LIST.filter { it.first == ApparelAttributeSlugs.OCCASION }

        val topThreeFromEachAttribute = sortedAestheticAttributes.subList(0, 3) + sortedOccasionAttributes.subList(0, 3)
        val randomSelectedAttributes = listOf(
            sortedAestheticAttributes.subList(3).random(),
            sortedOccasionAttributes.subList(3).random(),
        )

        return (topThreeFromEachAttribute + randomSelectedAttributes).shuffled()
    }
}
