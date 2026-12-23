# RET-402 — Cart badge shows the wrong item count after a removal

Linear Idea: <https://linear.app/faire/issue/RET-402/cart-badge-shows-wrong-item-count-after-removal>
Team: Retailer Growth · Label: Idea · State: Triage

## Customer problem

After a retailer removes a product from their cart, the cart badge keeps showing the old item
quantity until a full page reload, so the cart looks wrong.

## Why now

It is a visible correctness bug on a high-traffic surface and it is cheap to fix.

## Hypothesis

Recomputing the badge count from cart state on removal makes the count correct immediately.

## Supporting evidence

Reproduced on web and mobile web; two support tickets this month.

## Routing

Owning pod: Retailer Growth (surface: cart, status: Clean)
