# Staging fulfillment inventory simulation

The simulator reserves unmapped products for simulated fulfillment by creating ShipBob matches with `sim-` IDs.
Staging product jobs skip those matches so a real sync cannot replace them while simulated requests still refer to them.

There is no in-place reset. To test real ShipBob sync after a simulation, use a fresh staging product and sync it to
ShipBob before running the simulator. Do not delete or replace the original simulated matches: existing fulfillment
requests can still reference those rows.
