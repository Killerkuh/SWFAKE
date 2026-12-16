# Transwarp

`/tick transwarp <ticks>` runs a region forward in SlopStone instead of the server. BauSystem writes the region's
tick state as a snapshot, sends it to the SlopStone service over a Unix domain socket, polls the job and fetches the
result. Loading the result replaces the region's state.

## Snapshot contents

A snapshot is the complete tick state of one region at a tick boundary (after the network phase, before the next
`tickTime`). Everything SlopStone's `Level` serializes is either a snapshot field or derived/transient state
(listed at the end of this section). The result of a job is a snapshot in the same format.

Conventions:

- **Universe = region box.** Nothing in a region ever leaves it, so outside positions read as air in SlopStone and
  that never matters.
- **Order is data.** Lists filtered out of a world-wide Paper structure keep their relative order.
- **Times are absolute** in the clock of the snapshot (`game_time`, `server_tick`). The loader shifts them.
- **Randomness is not transferred.** The service seeds SlopStone's random streams from `game_time`.
- The service always runs with `ActivationMode::AllActive` (everything ticks as if a player were nearby),
  `tnt_explosions = true`, no protected regions, performance switches at their defaults.

### Header and options

| Field                          | Paper source                      | SlopStone target                     |
|--------------------------------|-----------------------------------|--------------------------------------|
| `min`, `size`                  | region area                       | `Universe { min, size }`             |
| `game_time`                    | `ServerLevel.getGameTime()`       | `options.game_time_start`            |
| `server_tick`                  | `MinecraftServer.currentTick`     | `options.server_tick_start`          |
| `sub_tick_count`               | `Level.subTickCount`              | `level.sub_tick_count`               |
| `next_entity_id`               | `Entity.ENTITY_COUNTER`           | `options.first_entity_id`            |
| `do_tile_drops`                | game rule `doTileDrops`           | `options.do_tile_drops`              |
| `water_source_conversion`      | game rule `waterSourceConversion` | `options.water_source_conversion`    |
| `lava_source_conversion`       | game rule `lavaSourceConversion`  | `options.lava_source_conversion`     |
| `max_chained_neighbor_updates` | server property                   | `level.max_chained_neighbor_updates` |

### Blocks

A palette of block state strings (`minecraft:repeater[delay=2,facing=north,locked=false,powered=true]`) and one
palette index per position in SlopStone's `Universe::index` order: x fastest, then z, then y. Fluids are part of
the block state. The palette also holds the states referenced by moving pistons and falling blocks.

### Block entities

In registration order: the ticking ones (moving pistons, hoppers) in the order of `Level.blockEntityTickers`, the
others anywhere. The block at the position must fit (a container block, `minecraft:moving_piston`, a comparator).
Other block entities (signs, banners, ...) are not sent.

**Moving piston** (`PistonMovingBlockEntity`). Read from the fields, never from NBT: `saveAdditional` writes
`progressO` as the progress. `movedState`, `direction`, `extending`, `isSourcePiston`, `progress`, `progressO`,
`lastTicked`. `deathTicks` is client-only.

**Comparator** (`ComparatorBlockEntity`): `output`.

**Container** (chest, trapped chest, barrel, shulker box, hopper, dispenser, dropper, jukebox): all slots, and for
hoppers `cooldownTime` and `tickedGameTime`. Other containers send `-1` and `0` for those two.

### Scheduled ticks

`block_ticks` and `fluid_ticks` from `LevelTicks.allContainers` (the chunks the region touches), filtered to the
region: `pos`, `type`, `triggerTick`, `priority`, `subTickOrder`. The order within a list doesn't matter.
Overdue ticks (`triggerTick < game_time`) are sent as they are.

### Block events, torch burnout

`ServerLevel.blockEvents` filtered to the region, in queue order: `pos`, `block`, `paramA`, `paramB`.
`Level.redstoneUpdateInfos` filtered to the region, in deque order: `pos`, `when`.

### Entities

Simulated types: item, falling block, primed TNT, small fireball, in the order of `ServerLevel.entityTickList`.
Players and visual entities (displays, markers, interactions) are not sent and stay untouched on load.

Fields: see the encoding below. Each one has the same name in Paper's `Entity` (or the subclass) and SlopStone's
`Entity`, except `water_height`/`lava_height` (Paper's `fluidHeight` map, keys `FluidTags.WATER`/`LAVA`),
`supporting_block` (`mainSupportingBlockPos`), `old_pos` (`xo`, `yo`, `zo`), `delta` (`getDeltaMovement()`),
`movements` (`movementThisTick`).

Section order (Moonrise `ChunkEntitySlices`) is not transferred: both sides add entities in tick order, so after an
import or a load every section lists its entities in tick order.

### Derived or transient, not sent

`World` caches, `handling_tick`, the neighbor updater, `capture`, `pendingBlockEntityTickers`, `toRunThisTick`,
`blockEventsToReschedule` (all idle or empty at a tick boundary), hopper `facing` (derived from the block state),
`random_sequences`, `level_random`, `entity_random`, `rng`, `tracer`, `jit`, `profile`.

## Refusals

BauSystem refuses to submit, with a message, when the region contains:

- an entity of a type SlopStone does not simulate, other than players and visual entities,
- primed TNT with `isIncendiary` set,
- a daylight detector (its block entity ticks and SlopStone doesn't simulate it),
- or when the world's redstone implementation is not Eigencraft.

The service fails a job whose snapshot it cannot parse (unknown block states, items, components).

## Loading a result

BauSystem replaces the region on the main thread between ticks:

1. Remove the simulated state in the region: simulated entities, scheduled block and fluid ticks, block events,
   torch burnout entries, block entities. Players and visual entities stay.
2. Set the blocks without updates (`UPDATE_CLIENTS | UPDATE_SKIP_ALL_SIDEEFFECTS`, no `onPlace`, no drops).
3. Create the block entities in the snapshot's order with their fields, so their tickers are appended to
   `blockEntityTickers` in that order.
4. Shift every absolute time by `now - result.game_time`, or by `currentTick - result.server_tick` for
   `activated_tick` and `activated_immunity_tick`: `trigger_tick`, torch `when`, `last_ticked`, `ticked_game_time`,
   `piston_deltas_game_time`.
5. Rebase `sub_tick_order`: sort the loaded ticks by it, renumber them from Paper's current `subTickCount` in that
   order and advance `subTickCount` past them.
6. Schedule the ticks, append the block events and torch toggles in order.
7. Spawn the entities in order with fresh Paper ids and the snapshot's fields.

## Encoding

Big-endian, the same as `java.io.DataOutputStream`:

| Type                | Bytes                                                      |
|---------------------|------------------------------------------------------------|
| `u8`, `i8`          | 1                                                          |
| `bool`              | `u8`, 0 or 1                                               |
| `u16`, `i32`, `i64` | 2, 4, 8                                                    |
| `f32`, `f64`        | IEEE 754 bits (`writeFloat`, `writeDouble`), 4, 8          |
| `str`               | `i32` byte length, UTF-8 bytes (not `writeUTF`)            |
| `pos`               | `i32 x, i32 y, i32 z`                                      |
| `vec3`              | `f64 x, f64 y, f64 z`                                      |
| `uuid`              | 16 bytes (most significant `i64`, least significant `i64`) |
| `list<T>`           | `i32 n`, then `n` times `T`                                |

`direction`: `u8` in `Direction` order `DOWN, UP, NORTH, SOUTH, WEST, EAST` (0..5). `priority`: `i8`
`TickPriority.getValue()` (-3..3). `state`: `i32` palette index.

### Snapshot

```
u32   magic 0x54525750 ("TRWP")
u16   version 1
pos   min
i32   size_x, size_y, size_z
i64   game_time
i32   server_tick
i64   sub_tick_count
i32   next_entity_id
bool  do_tile_drops
bool  water_source_conversion
bool  lava_source_conversion
i32   max_chained_neighbor_updates
list<str>            palette
list<Run>            blocks          Run = state, i32 length; lengths add up to size_x * size_y * size_z
list<BlockEntity>    block_entities
list<Tick>           block_ticks     type is a block id ("minecraft:repeater")
list<Tick>           fluid_ticks     type is a fluid id ("minecraft:flowing_water")
list<BlockEvent>     block_events
list<TorchToggle>    torch_toggles
list<Entity>         entities
```

```
BlockEntity = u8 kind, pos, then
  kind 0, moving piston: state moved_state, direction, bool extending, bool is_source_piston,
                         f32 progress, f32 progress_o, i64 last_ticked
  kind 1, comparator:    i32 output
  kind 2, container:     list<Item> slots (exactly the container size), i32 cooldown_time, i64 ticked_game_time

Item        = str id ("" for an empty slot), i32 count, str components
              components: the DataComponentPatch encoded with DataComponentPatch.CODEC through
              RegistryOps<JsonElement>, as JSON text; "" for an empty patch
Tick        = pos, str type, i64 trigger_tick, i8 priority, i64 sub_tick_order
BlockEvent  = pos, str block, i32 a, i32 b
TorchToggle = pos, i64 when

Entity = u8 type (0 item, 1 falling block, 2 primed TNT, 3 small fireball), i32 id,
         vec3 pos, vec3 old_pos, vec3 delta,
         f64 bb_min_x, bb_min_y, bb_min_z, bb_max_x, bb_max_y, bb_max_z,
         f64 fall_distance, f64 water_height, f64 lava_height,
         i32 tick_count, i32 remaining_fire_ticks,
         u8 flags: bit 0 on_ground, 1 horizontal_collision, 2 vertical_collision, 3 vertical_collision_below,
                   4 on_ground_no_blocks, 5 no_physics, 6 first_tick, 7 was_touching_water
         bool is_temporarily_active,
         bool has_supporting_block, pos supporting_block (only if has_supporting_block),
         i64 activated_tick, i64 activated_immunity_tick,
         list<Movement> movements,       Movement = vec3 from, vec3 to, bool axis_independent
         vec3 stuck_speed_multiplier, vec3 piston_deltas, i64 piston_deltas_game_time,
         then by type
  0 item:          Item stack, i32 age, i32 pickup_delay, i32 health, i32 despawn_rate
  1 falling block: state state, i32 time, bool drop_item, bool cancel_drop, bool hurt_entities,
                   f32 fall_damage_per_distance, i32 fall_damage_max, pos start_pos
  2 primed TNT:    i32 fuse, f32 explosion_power
  3 small fireball: f64 acceleration_power
```

In a result, entities with `id >= ` the submitted `next_entity_id` were created by SlopStone.

## Service protocol

One request per connection. Both directions send one frame: `i32` length of the body, then the body. The service
closes the connection after its response.

Request body: `u8 op`, then

| op       | Request               | OK response                                                                                                                                                                                       |
|----------|-----------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1 submit | `i64 ticks`, snapshot | `uuid job`                                                                                                                                                                                        |
| 2 status | `uuid job`            | `u8 state` (0 queued, 1 running, 2 done, 3 failed), `i64 ticks_done`, `i64 ticks_total`, `i32 queue_position` (only if queued: 1-based, cancelled jobs not counted), `str error` (only if failed) |
| 3 fetch  | `uuid job`            | `i64 ticks_run`, snapshot. The job is removed.                                                                                                                                                    |
| 4 cancel | `uuid job`            | nothing. The job is stopped and removed.                                                                                                                                                          |

Response body: `u8 code`: 0 ok (then the OK response), 1 error (then `str message`), 2 unknown job.

The service runs jobs on a fixed number of worker threads, oldest first. A cancelled job stops at the next tick
boundary through `Simulation::run_until`. Results that are not fetched are dropped after a timeout (10 minutes).
