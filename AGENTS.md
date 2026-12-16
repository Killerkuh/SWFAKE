# Agents

## Plugin tests

The Paper plugins have Kotlin specs in `<Project>/testsrc/` that run with [Assayer](https://github.com/Chaoscaot/Assayer) inside a real Paper server (setup in `buildSrc/src/main/kotlin/steamwar.assayer.gradle.kts`).

- Each project starts its own server, which takes minutes. `build`, `check` and the CI skip the specs, so run them yourself when you change a plugin: `./gradlew :BauSystem:test`.
- `./gradlew test` runs the specs of all plugins, at most two servers at once.
- Configs the plugin needs on the server go in `<Project>/testserver/`, the world template in `<Project>/testworld/`.
