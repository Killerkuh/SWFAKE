# Transwarp

`/tick transwarp <ticks>` advances a region in SlopStone instead of on the server. BauSystem snapshots the region's
tick state, submits it to the SlopStone service over a Unix domain socket, polls until done, and replaces the region's
state when the result is loaded.

## Snapshot contents

A snapshot captures a region's complete tick state at a tick boundary (after the network phase, before the next
`tickTime`). Every field SlopStone's `Level` serializes is either included below or omitted as derived/transient. Job
results use the same format.

Conventions:

- **Universe = region box.** Nothing in a region leaves it; positions outside read as air in SlopStone.
- **Order is preserved.** Lists filtered from world-wide Paper structures keep their relative order.
- **Absolute timestamps.** All times use the snapshot's `game_time` or `server_tick` clock and are shifted on load.
- **RNG is not transferred.** The service seeds SlopStone's random streams from `game_time`.
- **Fixed service options.** The service always runs with `ActivationMode::AllActive`, `tnt_explosions = true`, no
  protected regions, and default performance switches.

### Header and options

| Field                          | Paper source                      | SlopStone target                     |
|--------------------------------|-----------------------------------|--------------------------------------|
| `min`, `size`                  | region area                       | `Universe { min, size }`             |
| `game_time`                    | `ServerLevel.getGameTime()`       | `options.game_time_start`            |
| `server_tick`                  | `MinecraftServer.currentTick`     | `options.server_tick_start`          |
| `sub_tick_count`               | `Level.subTickCount`              | `level.sub_tick_count`               |
| `next_entity_id`               | `Entity.ENTITY_COUNTER + 1`       | `options.first_entity_id`            |
| `do_tile_drops`                | game rule `doTileDrops`           | `options.do_tile_drops`              |
| `water_source_conversion`      | game rule `waterSourceConversion` | `options.water_source_conversion`    |
| `lava_source_conversion`       | game rule `lavaSourceConversion`  | `options.lava_source_conversion`     |
| `max_chained_neighbor_updates` | server property                   | `level.max_chained_neighbor_updates` |

### Blocks

A palette of block state strings (e.g. `minecraft:repeater[delay=2,facing=north,locked=false,powered=true]`) and one
palette index per position in `Universe::index` order (x fastest, then z, then y). Fluids are part of the block state.
Moving pistons and falling blocks also index into this palette.

### Block entities

Ticking block entities (moving pistons, hoppers) appear in `Level.blockEntityTickers` order; non-ticking ones may
appear in any order. Each entry must match the block at its position. Other block entities (signs, banners, etc.) are
omitted.

- **Moving piston** (`PistonMovingBlockEntity`): `movedState`, `direction`, `extending`, `isSourcePiston`, `progress`,
  `progressO`, `lastTicked` (`deathTicks` is client-only). Read directly from fields, not NBT (`saveAdditional` writes
  `progressO` as progress).
- **Comparator** (`ComparatorBlockEntity`): `output`.
- **Container** (chest, trapped chest, barrel, shulker box, hopper, dispenser, dropper, jukebox): all slots, plus
  `cooldownTime` and `tickedGameTime` for hoppers (`-1` and `0` for other containers).

### Scheduled ticks

`block_ticks` and `fluid_ticks` from the region's chunks (`LevelTicks.allContainers`), filtered to the region: `pos`,
`type`, `triggerTick`, `priority`, `subTickOrder`. List order does not matter; overdue ticks
(`triggerTick < game_time`) are sent as-is.

### Block events and torch burnout

- `ServerLevel.blockEvents`, filtered to the region in queue order: `pos`, `block`, `paramA`, `paramB`.
- `Level.redstoneUpdateInfos`, filtered to the region in deque order: `pos`, `when`.

### Entities

Simulated types (item, falling block, primed TNT, small fireball) are sent in `ServerLevel.entityTickList` order.
Players and visual entities (displays, markers, interactions) are omitted and left untouched on load.

Field names in [Encoding](#encoding) match Paper and SlopStone, except: `water_height`/`lava_height` (`fluidHeight`
for `FluidTags.WATER`/`LAVA`), `supporting_block` (`mainSupportingBlockPos`), `old_pos` (`xo`, `yo`, `zo`), `delta`
(`getDeltaMovement()`), and `movements` (`movementThisTick`).

Section order (Moonrise `ChunkEntitySlices`) is not transferred; both sides insert entities in tick order, so every
section ends up in tick order.

### Omitted (derived or transient)

- **Idle or empty at a tick boundary:** `handling_tick`, neighbor updater, `capture`, `pendingBlockEntityTickers`,
  `toRunThisTick`, `blockEventsToReschedule`.
- **Derived or runtime-only:** `World` caches, hopper `facing` (from block state), `random_sequences`, `level_random`,
  `entity_random`, `rng`, `tracer`, `jit`, `profile`.

## Refusals

BauSystem refuses submission if:

- the world's redstone implementation is not Eigencraft,
- the region contains an unsupported entity (anything other than simulated types, players, and visual entities),
- the region contains primed TNT with `isIncendiary` set, or
- the region contains a daylight detector (ticks a block entity SlopStone does not simulate).

The service fails jobs whose snapshot it cannot parse (unknown block states, items, or components).

## Loading a result

BauSystem validates the result, then replaces the region on the main thread between ticks:

1. Clear simulated state in the region: simulated entities, scheduled block and fluid ticks, block events, torch
   burnout entries, and transferred block entities (players and visual entities stay).
2. Set changed blocks without side effects (`UPDATE_CLIENTS | UPDATE_SKIP_ALL_SIDEEFFECTS`; no updates, `onPlace`, or
   drops).
3. Create block entities in snapshot order so their tickers append to `blockEntityTickers` in that order.
4. Shift absolute timestamps: `trigger_tick`, torch `when`, `last_ticked`, `ticked_game_time`, and
   `piston_deltas_game_time` by `now - result.game_time`; `activated_tick` and `activated_immunity_tick` by
   `currentTick - result.server_tick`.
5. Rebase `sub_tick_order`: sort loaded ticks by their snapshot `sub_tick_order` and assign sequential values from
   Paper's `subTickCount` (advancing it).
6. Schedule the ticks, and append block events and torch toggles in order.
7. Spawn entities in order with fresh Paper IDs and their snapshot fields.

## Encoding

Big-endian, matching `java.io.DataOutputStream`:

| Type                       | Format                                               |
|----------------------------|------------------------------------------------------|
| `u8`, `i8`                 | 1 byte                                               |
| `bool`                     | `u8`, 0 or 1                                         |
| `u16`, `u32`, `i32`, `i64` | 2, 4, 4, 8 bytes                                     |
| `f32`, `f64`               | IEEE 754 (`writeFloat`, `writeDouble`), 4 or 8 bytes |
| `str`                      | `i32` byte length, UTF-8 bytes (not `writeUTF`)      |
| `pos`                      | `i32 x, i32 y, i32 z`                                |
| `vec3`                     | `f64 x, f64 y, f64 z`                                |
| `uuid`                     | 16 bytes (MSB `i64`, LSB `i64`)                      |
| `list<T>`                  | `i32 n`, then `n` items of `T`                       |
| `direction`                | `u8` (`DOWN, UP, NORTH, SOUTH, WEST, EAST` = 0..5)   |
| `priority`                 | `i8` (`TickPriority.getValue()`, -3..3)              |
| `state`                    | `i32` palette index                                  |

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
list<Run>            blocks          Run = state, i32 length (sum = size_x * size_y * size_z)
list<BlockEntity>    block_entities
list<Tick>           block_ticks     type is a block id ("minecraft:repeater")
list<Tick>           fluid_ticks     type is a fluid id ("minecraft:flowing_water")
list<BlockEvent>     block_events
list<TorchToggle>    torch_toggles
list<Entity>         entities
```

```
BlockEntity = u8 kind, pos, then:
  0 moving piston: state moved_state, direction, bool extending, bool is_source_piston,
                   f32 progress, f32 progress_o, i64 last_ticked
  1 comparator:    i32 output
  2 container:     list<Item> slots (container size), i32 cooldown_time, i64 ticked_game_time

Item        = str id ("" if empty), i32 count, str components
              components: JSON-encoded DataComponentPatch via DataComponentPatch.CODEC and
              RegistryOps<JsonElement> ("" if empty)
Tick        = pos, str type, i64 trigger_tick, priority, i64 sub_tick_order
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
         bool has_supporting_block, pos supporting_block (if true),
         i64 activated_tick, i64 activated_immunity_tick,
         list<Movement> movements,       Movement = vec3 from, vec3 to, bool axis_independent
         vec3 stuck_speed_multiplier, vec3 piston_deltas, i64 piston_deltas_game_time,
         then by type:
  0 item:           Item stack, i32 age, i32 pickup_delay, i32 health, i32 despawn_rate
  1 falling block:  state state, i32 time, bool drop_item, bool cancel_drop, bool hurt_entities,
                    f32 fall_damage_per_distance, i32 fall_damage_max, pos start_pos
  2 primed TNT:     i32 fuse, f32 explosion_power
  3 small fireball: f64 acceleration_power
```

In a result, entities with `id >= next_entity_id` (from the submitted header) were created by SlopStone.

## Service protocol

One request per connection. Each message is a single length-prefixed frame (`i32` body length + body); the service
closes the connection after responding.

- **Request body:** `u8 op` followed by the op's payload.
- **Response body:** `u8 code` — `0` ok (followed by the OK payload), `1` error (`str message`), `2` unknown job.

| op       | Request               | OK response                                                                                                                                                                      |
|----------|-----------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1 submit | `i64 ticks`, snapshot | `uuid job`                                                                                                                                                                       |
| 2 status | `uuid job`            | `u8 state` (0 queued, 1 running, 2 done, 3 failed), `i64 ticks_done`, `i64 ticks_total`, `i32 queue_position` (if queued; 1-based, excluding cancelled), `str error` (if failed) |
| 3 fetch  | `uuid job`            | `i64 ticks_run`, snapshot (removes job)                                                                                                                                          |
| 4 cancel | `uuid job`            | empty (stops and removes job)                                                                                                                                                    |

Jobs run FIFO on a fixed worker pool. Cancelled jobs stop at the next tick boundary via `Simulation::run_until`.
Unfetched results expire after 10 minutes.
