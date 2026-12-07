Formatting rules (indentation, braces, blank lines, line endings) are also defined in `.editorconfig`, which IntelliJ applies automatically.

## Code styling

### Brackets
Never:

if statement without brackets with body on next line:

DONT:
```java
if (condition == true)
    doShit();
```

DO:
```java
if (condition == true) {
    doShit();
}

if (condition == true) doShit();
```

### Blank lines
- No one-line method bodies like `public int order() { return 2; }`. Expand them.
- Put a blank line after the class declaration and between methods.
- No blank line before a closing brace.
- Consecutive fields don't need blank lines between them.

### Others

No unused imports

No reformatting mixed into functional PRs

**No leftovers:** commented-out code, `if (true) return;` debug lines (#232), or unresolved TODOs.

### Naming

Names must describe the thing

No opaque abbreviations for features or commands

Fields use lowerCamelCase

YAML config keys are PascalCase

## Utility

### Mixins

Prefer the available mixins over reflections

### Linkage system

DONT enable manually

DO use the linkage system 

```java
@Linked
public class MyClass implements Enable {
    @Override
    public void enable() {
        ...
    }
}
```

**se `@LinkedInstance`** instead of a self-assigned static `instance`

### Existing infrastructure

**Reuse existing infrastructure** instead of building a parallel one:

| Instead of                | Use                                |
|---------------------------|------------------------------------|
| A new Reflection class    | The existing one                   |
| A custom `Promise`        | `CompletableFuture`                |
| Counting players yourself | `Bukkit.getOnlinePlayers().size()` |
| Per-player maps           | `SWPlayer`                         |
| `new BukkitRunnable`      | `BauSystem.runTaskLater`           |
| A new literal SubMessage  | `PLAIN_STRING`                     |
| Hand-built GUIs           | The new inventory system           |
| A custom fill             | The existing world reset           |

### Commands (SWCommand)

- Most `@Register` has a `description` help key
- Help messages show the syntax, never a colon: `§8/§ecmd §8[§7arg§8] §8- §7Text`
- Write `@Register` and `@Validator`, not `AbstractSWCommand.Register`
- Use one toggle instead of separate `start` and `stop` subcommands
- Use `@StaticValue` for fixed literals instead of a custom mapper or enum
- Parse and validate in a `TypeMapper`, not in the command body. Extend the existing mapper rather than adding a parallel command.
- Hidden or internal commands get `noTabComplete = true`.

### Translations

- **No hardcoded user-facing text** (#178, #248, #406). Experimental features are the one accepted exception (#406).
- Every key goes in the base `.properties` (English). The `_de` file only holds keys whose text differs (#465).
- **Parameterise with `{0}`** instead of one key per value.
- When you remove a feature, remove its keys too.

### Configuration

- **Per-gamemode settings go in `GameModeConfig`** (CommonCore), in the right section such as `Arena`. Not in FightSystem `Config` and not as system properties.
- Each field gets Javadoc plus `@implSpec` for its default.
- Each YAML key gets a comment above it and `# defaults to X if missing`.
- Hardcoded item or material sets belong in config. Prefer a list of blocks over several boolean flags.
- **Register listeners or tasks only when their flag is on.** Then the code doesn't re-check the flag inside.
- A flag's default should be makes sense, and the scoreboard usually hides it while it's at the default.

### Paper vs Spigot

Prefer the Paper API over spigot-api

### Performance and threading

- **Tick budget:** tool calls get at most 30–40 ms per tick. Anything longer is split across ticks.
- **No database queries on hot paths:** every chat message, every server connect (#40). Don't call `now()` on every tab-complete.
- Throttle updates players see. Players spam right-click.
- No world access from the Netty thread or async code.
- No `synchronized` around blocking work or logging.
- A new query needs a matching index. Don't re-read a row right after inserting it. Don't add SQL API methods for things the existing API already covers.
- **Prevent leaks:** clear maps when a player closes or quits and drop dead entities. Unregister with `HandlerList.unregisterAll`.

### Common Core

Avoid touching common core if the change can reasonably be done outside it.

### Velocity Core Persistent

Avoid touching Velocity core persistent if possible. Any change requires a full restart.

### Whitelist not Blacklist

If Whitelists are possible they are generally better than Blacklists

### Exceptions

Prefer not having exceptions in control flow

Avoid silent try/catch that swallows errors.

### Prefer Java Records over Lombok @Data

### Group things by concern

### Avoid over-engineering

If a small change can fix it, use a small change