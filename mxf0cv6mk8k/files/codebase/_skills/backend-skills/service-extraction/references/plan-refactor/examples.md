# Service Extraction Plan Examples

## Example: Planning a Shipping Service Refactor

**Scenario**: Moving `ShipmentPurchaseService` to the `:shipping` module.

1. **Identify module**: `:shipping`
2. **Read architecture doc**: `shipping/src/main/resources/shipping_service_architecture.md`
   - Confirms `shipments` table is read/write in shipping service
   - Confirms `brand_orders` is read-only in shipping service
   - Confirms `DbAddress` stays in monolith; reference via `Token<Address>`
3. **Check dependencies**: `ShipmentPurchaseService` accesses `DbShipment`, `DbBrandOrder`,
   `DbAddress`
4. **Plan entity strategy**:
   - `DbShipment` -> migrating entity (move to `shipping-migrating-persistence`)
   - `DbBrandOrder` -> token reference only (`Token<BrandOrder>` on `DbShipment`)
   - `DbAddress` -> passed in request or fetched via RPC; no local entity
5. **Communication**: Shipping service emits events when shipment state changes; monolith
   updates brand order status in response
6. **Migration plan**: Migrate `DbShipment` first -> then move `ShipmentPurchaseService`

## Example: Checking What a Service Can Access

**Scenario**: "Can the shipping service write to the `order_items` table?"

1. Read `shipping/src/main/resources/shipping_service_architecture.md`
2. Check the "Read/write tables" section — `order_items` is not listed
3. Check the "Read-only tables" section — `order_items` is not listed there either
4. **Conclusion**: The shipping service should not access `order_items`. Flag this if existing
   code does so.
