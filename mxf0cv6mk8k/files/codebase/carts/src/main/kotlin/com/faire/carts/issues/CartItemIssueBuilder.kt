package com.faire.carts.issues

import com.faire.address.Country
import com.faire.carts.validators.CurrencyLocaleKeyLoader
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toCurrencyUnit
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Action.ACK
import com.faire.proto.data.CartItemIssue.Action.CHANGE_QUANTITY
import com.faire.proto.data.CartItemIssue.Action.REMOVE
import com.faire.proto.data.CartItemIssue.Reason.ALCOHOL_RESTRICTED_REGION
import com.faire.proto.data.CartItemIssue.Reason.CATEGORY_RESTRICTED_REGION
import com.faire.proto.data.CartItemIssue.Reason.CUSTOMIZATION_INACTIVE
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_NOT_AVAILABLE
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_UNDER_MINIMUM
import com.faire.proto.data.CartItemIssue.Reason.INSUFFICIENT_STOCK
import com.faire.proto.data.CartItemIssue.Reason.INVALID_MOQ
import com.faire.proto.data.CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING
import com.faire.proto.data.CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER
import com.faire.proto.data.CartItemIssue.Reason.MISSING_CUSTOMIZATION
import com.faire.proto.data.CartItemIssue.Reason.PREORDER_RESTRICTED_UNVERIFIED_RETAILER
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_COMPOSITION_CHANGED
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_MISSING_COLLECTION_ID
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_GEO_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK
import com.faire.proto.data.CartItemIssue.Reason.REGION_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.RETAILER_PLATFORM_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.STALE_CUSTOMIZATION_VALUE
import com.faire.proto.data.CartItemIssue.Reason.STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.STALE_TESTER_PRESENT
import com.faire.proto.data.CartItemIssue.Reason.TESTER_WITH_STALE_PRICE
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * This keeps all instances of CartItemIssues consistent by providing one creator
 * per reason type. The actions and messages for each reason must be equal.
 * More details here: https://www.notion.so/faire/Fix-Cart-Documentation-969e3139c6314849aee0dce2ed7397ed
 */
@Singleton
class CartItemIssueBuilder @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val moneyChanger: MoneyChanger,
    private val currencyLocaleKeyLoader: CurrencyLocaleKeyLoader,
) {
    /**
     * An option was added w/o a productCollectionId that now is part of a prepack collections.
     * Options used in prepacks are required to be sold in prepacks.
     * This can happen if the brand changed an option from being sold as single item to a prepack.
     *
     * *Actions*: since the option will likely not respect the newly required prepack ratio,
     * it will just be removed. This can be of type REMOVE.
     * We could try to offer some sort of "CHANGE QUANTITY" here but it would be tricky because we don't know
     * which prepack to choose if there are more than one.
     * So this might require an advanced "PRE PACK CHOOSE" action if we want to go further in the future.
     */
    fun missingPrePack(): CartItemIssue {
        return CartItemIssue(
            reason = PRE_PACK_MISSING_COLLECTION_ID,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(PRE_PACK_MISSING_COLLECTION_ID)),
        )
    }

    /**
     * Find items that a part of a prepack that has been deactivated.
     * This can happen if the option was added as part of pack but then the pack was deactivated by the brand.
     *
     * *Actions*: we have to remove the item, there is no other option. This can be of type REMOVE.
     */
    fun deactivatedPrePack(): CartItemIssue {
        return CartItemIssue(
            reason = PRE_PACK_DEACTIVATED,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(PRE_PACK_DEACTIVATED)),
        )
    }

    /**
     * Check that each prepack that is in the cart contains all the expected options in the expected quantity ratios.
     * Basically options that are part of prepacks can only be sold as prepacks; this makes sure the ratio of the
     * prepacks are respected.
     *
     * For this particular composition change, the options in the cart have either incorrect ratios or items have been
     * removed or added to the prepack configuration.
     *
     * *Actions*: we can just remove, change the quantity to a valid prepack composition or try to auto fix.
     */
    fun prePackCompositionChanged(ratio: String, suggestedQuantity: Long): CartItemIssue {
        return CartItemIssue(
            reason = PRE_PACK_COMPOSITION_CHANGED,
            actions = listOf(REMOVE, CHANGE_QUANTITY),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(PRE_PACK_COMPOSITION_CHANGED), ratio),
            suggestedQuantity = suggestedQuantity,
        )
    }

    /**
     * This only applies for online-only and social media retailers; so performance hits are reduced.
     * However, for those retailers, it requires checking ELEVATE relationship with every brand that is
     * `forbidsOnlineOnlyRetailers`.
     * This might cause some performance increase but it's limited scope because only apply to those pairs of retailers.
     * Currently it checks brand per brand, we could possible improve that with a single query if it becomes of concern.
     *
     * I wonder if this is also checked before adding to cart. Hopefully this only happens if at least one of
     * { retailer.isOnline, brand.forbidsOnlineOnlyRetailers, retailer ⇔ brand ELEVATE relationship } changes,
     * which seems to be extremely unlikely.
     *
     * *Action*: the items are just removed. There is nothing else we can do.
     */
    fun retailerPlatformRestrictedItem(): CartItemIssue {
        return CartItemIssue(
            reason = RETAILER_PLATFORM_RESTRICTED_ITEM,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(RETAILER_PLATFORM_RESTRICTED_ITEM)),
        )
    }

    fun retailerRegionRestrictedItem(): CartItemIssue {
        return CartItemIssue(
            reason = REGION_RESTRICTED_ITEM,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(REGION_RESTRICTED_ITEM)),
        )
    }

    /**
     * This applies to products that are not available in the retailer's country or state.
     * This is different from REGION_RESTRICTED_ITEM which is brand-level restriction.
     */
    fun productGeoRestrictedItem(): CartItemIssue {
        return CartItemIssue(
            reason = PRODUCT_GEO_RESTRICTED_ITEM,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(PRODUCT_GEO_RESTRICTED_ITEM)),
        )
    }

    /**
     * This applies to alcohol products that are only available to retailers in select regions.
     */
    fun alcoholRestrictedRegion(): CartItemIssue {
        return CartItemIssue(
            reason = ALCOHOL_RESTRICTED_REGION,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(ALCOHOL_RESTRICTED_REGION)),
        )
    }

    /**
     * This applies to products that are only available to retailers in select category and regions.
     */
    fun categoryRestrictedRegion(taxonomyTypeName: String): CartItemIssue {
        return CartItemIssue(
            reason = CATEGORY_RESTRICTED_REGION,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(CATEGORY_RESTRICTED_REGION), taxonomyTypeName),
        )
    }

    /**
     * If the cart item is said to have a tester but the product option no longer has it.
     * This can happen if an option had a tester but the brand removed.
     *
     * *Action*: remove the tester from the cart item. This is just an ACK action; not much we can do.
     */
    fun staleTesterPresent(): CartItemIssue {
        return CartItemIssue(
            reason = STALE_TESTER_PRESENT,
            actions = listOf(REMOVE, ACK),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(STALE_TESTER_PRESENT)),
            updatedCartInformation = CartItemIssue.UpdatedCartItemInformation(hasTester = false),
        )
    }

    /**
     * If a cart item had a tester with a given price and the option has a different price.
     * This can happen if an option had a tester with a price and the brand changed the price after the item was added to
     * cart.
     *
     * *Action*: just update the price; this is just an ACK action. We can also allow removal of course.
     */
    fun testerWithStalePrice(
        cartItemToken: Token<TokenType.CART_ITEM>,
        fromValue: FaireMoney,
        toValue: FaireMoney,
    ): CartItemIssue {
        val from = moneyFormatter.format(fromValue)
        val to = moneyFormatter.format(toValue)

        return CartItemIssue(
            cartItemToken = cartItemToken.id,
            reason = TESTER_WITH_STALE_PRICE,
            actions = listOf(REMOVE, ACK),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(TESTER_WITH_STALE_PRICE), from, to),
            updatedCartInformation = CartItemIssue.UpdatedCartItemInformation(
                testerPrice = toValue,
            ),
        )
    }

    /**
     * This is the definition of deactivated:
     *   !brand.active || !product.isForSale || !productOption.isForSale
     *
     * *Action*: remove; nothing we can do.
     */
    fun productDeactivated(): CartItemIssue {
        return CartItemIssue(
            reason = PRODUCT_DEACTIVATED,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(PRODUCT_DEACTIVATED)),
        )
    }

    fun productOutOfStock(): CartItemIssue {
        return CartItemIssue(
            reason = PRODUCT_OUT_OF_STOCK,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(PRODUCT_OUT_OF_STOCK)),
        )
    }

    /**
     * This just verifies MOQ; if the current quantity on the cart is ≥ than the current MOQ.
     * Of course, this can happen if the brand changed the MOQ.
     *
     * *Action*: we increase the quantity to match MOQ.
     * This would be of change quantity type of action, increase flavour. We can allow for a custom picker.
     */
    fun invalidMOQ(newMoq: Long): CartItemIssue {
        return CartItemIssue(
            reason = INVALID_MOQ,
            actions = listOf(REMOVE, CHANGE_QUANTITY),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(INVALID_MOQ), newMoq),
            suggestedQuantity = newMoq,
        )
    }

    /**
     * This just verifies MOQ; if the current quantity on the cart is <= than the current MOQ.
     * For open sizing MOQ is max(perStyleMinOrderQuantity, customizationMinOrderQuantity)
     * Of course, this can happen if the brand changed the MOQ.
     *
     * *Action*: we remove the item as no way to choose which option in the open sizing to increase quantity
     */
    fun invalidMOQOpenSizing(newMoq: Long): CartItemIssue {
        return CartItemIssue(
            reason = INVALID_MOQ_OPEN_SIZING,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(INVALID_MOQ_OPEN_SIZING), newMoq),
        )
    }

    /**
     * This checks if the cart item price is the same as the current price.
     * As expected, this can trigger if the brand changes prices.
     *
     * *Action*: in our case for the new api we can just get rid of this convoluted logic altogether.
     * This becomes either ACK or REMOVE based upon user choice.
     */
    fun stalePrice(
        fromValue: FaireMoney,
        toValue: FaireMoney,
        retailerCurrency: CurrencyUnit,
        retailerCountry: Country,
        localeKey: LocaleKey?,
    ): CartItemIssue {
        val currencyLocaleKey = currencyLocaleKeyLoader.getCurrencyLocaleKey(retailerCountry, localeKey)

        val (from, to) = if (retailerCurrency != fromValue.currency?.toCurrencyUnit()
            || retailerCurrency != toValue.currency?.toCurrencyUnit()
        ) {
            Pair(
                moneyFormatter.formatWithLocale(currencyLocaleKey, moneyChanger.convert(fromValue, retailerCurrency)),
                moneyFormatter.formatWithLocale(currencyLocaleKey, moneyChanger.convert(toValue, retailerCurrency)),
            )
        } else {
            Pair(
                moneyFormatter.formatWithLocale(currencyLocaleKey, fromValue),
                moneyFormatter.formatWithLocale(currencyLocaleKey, toValue),
            )
        }

        return CartItemIssue(
            reason = STALE_PRICE,
            actions = listOf(REMOVE, ACK),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(STALE_PRICE), from, to),
            updatedCartInformation = CartItemIssue.UpdatedCartItemInformation(
                price = toValue,
            ),
        )
    }

    /**
     * This checks if the cart item's customization is inactive.
     *
     * *Action*: remove; nothing we can do.
     */
    fun customizationInactive(): CartItemIssue {
        return CartItemIssue(
            reason = CUSTOMIZATION_INACTIVE,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(CUSTOMIZATION_INACTIVE)),
        )
    }

    /**
     * See [StaleCustomizationValueCartItemValidator] for what counts as stale.
     *
     * *Action*: remove; nothing we can do.
     */
    fun staleCustomizationValue(): CartItemIssue {
        return CartItemIssue(
            reason = STALE_CUSTOMIZATION_VALUE,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(STALE_CUSTOMIZATION_VALUE)),
        )
    }

    /**
     * *Note*: "case size" here means `unitMultiplier`. For some reason we have this confusing nomenclature.
     *
     * This checks if the current quantity is a multiple of the current unitMultiplier.
     * Of course this can trigger if the brand changes the unitMultiplier.
     *
     * Similarly to above, these has a few possible options. The first option is to add +1 to quantity.
     * If that satisfies the new unitMultiplier **and** the new price is below the "minimum" cap from above ($100 delta),
     * then the quantity is update with banner.
     * Else, it tries to reduce the quantity to the nearest multiple **below** (at least 1).
     * If the price difference is within that $100 cap, it does so with a banner. Else, it just removes w/o banner.
     *
     * *Action*: same as the others; this becomes CHANGE QUANTITY or REMOVE. No need to add custom checks.
     */
    fun invalidUnitMultiplier(unitMultiplier: Long, suggestedQuantity: Long): CartItemIssue {
        return CartItemIssue(
            reason = INVALID_UNIT_MULTIPLIER,
            actions = listOf(REMOVE, CHANGE_QUANTITY),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(INVALID_UNIT_MULTIPLIER), unitMultiplier),
            suggestedQuantity = suggestedQuantity,
        )
    }

    /**
     * This checks if the option current requires customization and lacks one.
     * This can be triggered by brands adding a required customization. The current fix is just remove w/o banner.
     *
     * *Action*: we can also REMOVE or we can have an "ADD CUSTOMIZATION" advanced option.
     */
    fun missingCustomization(): CartItemIssue {
        return CartItemIssue(
            reason = MISSING_CUSTOMIZATION,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(MISSING_CUSTOMIZATION)),
        )
    }

    /**
     * This checks to see if the quantity specified is more than what is available.
     *
     * *Action*: We can reduce the items selected to match available or remove
     */
    fun insufficientStock(suggestedQuantity: Long): CartItemIssue {
        return CartItemIssue(
            reason = INSUFFICIENT_STOCK,
            actions = listOf(REMOVE, CHANGE_QUANTITY),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(INSUFFICIENT_STOCK), suggestedQuantity),
            suggestedQuantity = suggestedQuantity,
        )
    }

    /**
     * A prepack in the cart has more packs than its sizes' stock can fill. The same issue goes on every item in the
     * pack, and [suggestedQuantity] is a number of packs rather than units.
     *
     * *Action*: we can reduce the pack count to what the stock can fill, or remove the pack.
     */
    fun prePackInsufficientStock(suggestedQuantity: Long): CartItemIssue {
        return CartItemIssue(
            reason = INSUFFICIENT_STOCK,
            actions = listOf(REMOVE, CHANGE_QUANTITY),
            message = stringTranslator.get(CartItemIssueTranslationKeys.PRE_PACK_INSUFFICIENT_STOCK, suggestedQuantity),
            suggestedQuantity = suggestedQuantity,
        )
    }

    /**
     * This checks to see if an item for an unverified retailer is coming from a brand that
     * disallows unverified retailers from placing preorders
     */
    fun preorderDisallowed(): CartItemIssue {
        return CartItemIssue(
            reason = PREORDER_RESTRICTED_UNVERIFIED_RETAILER,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(PREORDER_RESTRICTED_UNVERIFIED_RETAILER)),
        )
    }

    /**
     * This checks that the display cart item has its required minimum met, as defined in the corresponding
     * product based collection promo.
     */
    fun displayProductUnderMinimum(displayMinimum: FaireMoney): CartItemIssue {
        val displayMinimumString = moneyFormatter.format(displayMinimum)
        return CartItemIssue(
            reason = DISPLAY_PRODUCT_UNDER_MINIMUM,
            actions = listOf(REMOVE),
            message = stringTranslator.get(
                CartItemIssueTranslationKeys.getTranslationKey(DISPLAY_PRODUCT_UNDER_MINIMUM),
                displayMinimumString,
            ),
        )
    }

    fun displayProductNotAvailable(): CartItemIssue {
        return CartItemIssue(
            reason = DISPLAY_PRODUCT_NOT_AVAILABLE,
            actions = listOf(REMOVE),
            message = stringTranslator.get(CartItemIssueTranslationKeys.getTranslationKey(DISPLAY_PRODUCT_NOT_AVAILABLE)),
        )
    }
}
