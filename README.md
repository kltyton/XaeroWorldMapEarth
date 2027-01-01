# Xaero's World Map: Earth

**Explore terrain in 3D, from a single building to a whole-world overview.**

[Download](https://github.com/kltyton/XaeroWorldMapEarth/releases/latest) · [中文介绍](publishing/curseforge/text/zh_cn.md) · [Report an issue](https://github.com/kltyton/XaeroWorldMapEarth/issues)

Earth is a client-side addon for Xaero's World Map. Explore your world in 3D with Minecraft block models and resource-pack textures, switch between isometric, top-down and street views, and keep using your Xaero maps and waypoints.

![Isometric view of cherry groves, snowy mountains and a lake](publishing/curseforge/gallery/screenshots/01-isometric-overview.png)

## A village in motion

Right-click the 3D map and turn on **Miniature focus** to keep the center of a village sharp while nearby trees and distant roofs fall out of focus. Turn on **Live entities** to watch villagers walk to work. Both options start off. With live entities enabled, your single-player world keeps running while you browse the map. Multiplayer radar permissions still apply.

![A village seen with Miniature focus](publishing/curseforge/gallery/screenshots/12-village-focus.png)

With Earth Shaders enabled, hills cast longer shadows as the sun sets. Earth lights distant slopes and water according to the time and weather. Detailed terrain uses your selected Iris or Oculus pack.

![The world map in late afternoon](publishing/curseforge/gallery/screenshots/13-overview-sunset.png)

## Whole-world view

Open the world map and zoom with the wheel. The same view extends beyond the normal zoom range in isometric, top-down and free view. Earth prioritizes the visible terrain and keeps the HUD and the game world's render distance independent.

In a private single-player world, Earth automatically reads the visible parts of existing saves in the background. This preserves actual terrain changes and builds. In unknown areas of a standard Overworld it previews approximate landforms and biomes using the local world's seeded climate sampler. Actual observations and saved terrain take priority. Previews are display-only and cannot supply navigation targets. Earth never requests chunk generation or loads chunks into the game for the preview.

Both options are enabled by default. To opt out, set `automaticSavedTerrain` or `seedTerrainPreview` to `false` in the client configuration. On multiplayer servers Earth uses only records available to the client. Unavailable areas retain fog.

![Coastlines, mountain ranges and forests at world scale](publishing/curseforge/gallery/screenshots/10-world-overview.png)

Zoom in to bring out finer terrain around your focus. At the edge of recorded terrain, the preview adapts to nearby heights and colors. Detailed meshes use the selected shader pack when Earth Shaders is enabled. Distant preview terrain follows daylight and weather with simpler lighting.

![Earth Shaders over a forest and river](publishing/curseforge/gallery/screenshots/11-shader-forest.png)

## Download and installation

Download the JAR for your Minecraft version and loader, then place it in your client's `mods` folder.

**Required:**

- [Xaero's World Map](https://www.curseforge.com/minecraft/mc-mods/xaeros-world-map)
- [XaeroLib (Xlib)](https://www.curseforge.com/minecraft/mc-mods/xaerolib)
- [Fabric API](https://www.curseforge.com/minecraft/mc-mods/fabric-api) for Fabric releases

**Optional:** [Xaero's Minimap](https://www.curseforge.com/minecraft/mc-mods/xaeros-minimap) adds entity models to the map, using its radar filters and server permissions.

Version 0.1.6 bundles KltytonUI 1.3.2.4. Forge 1.18.2 and 1.19.2 remain on [0.1.4+hotfix](https://github.com/kltyton/XaeroWorldMapEarth/releases/tag/v0.1.4%2Bhotfix), which accepts servers without KltytonUI.

Earth limits detailed block geometry around the active focus according to zoom and the configured radius. Distant terrain uses Xaero's coarser mapped heights and colors. In surface mode, Earth starts with sections around the heightmap and follows exposed air into deeper sections at cave openings and overhangs. Set `isometricDetailDistance` between 64 and 2048 blocks to change the maximum radius. New configurations default to 768 blocks. Existing settings are preserved. Fast mode keeps its 192-block cap. The client schedules nearby tiles first and reuses indexed quad geometry for detailed terrain.

Earth terrain is enabled by default in Xaero's framebuffer minimap. Set `minimap3d=false` to use Xaero's original terrain. The minimap follows the saved world-map view and isometric pitch. Middle-drag rotates the isometric or top-down map and Earth saves each view's angle. Double-click **Isometric** to restore its default angle. With Xaero's north lock enabled, the minimap also follows the saved world-map yaw. With north lock disabled, Xaero aligns it with the player. Free-view rotation and movement last until you leave free view or close the world map. Xaero's terrain fills the minimap while Earth terrain is loading.

Use Xaero's Minimap Settings to change **Size** for the HUD frame. **Earth minimap zoom** in the minimap view settings adjusts Earth's independently saved zoom from 0.063x to 50.000x. The XaeroPlus **Minimap Scale Multiplier** controls the same value while Earth terrain is active. At 1.000x, the horizontal scale matches Xaero's original 2D minimap. Larger values show a closer view.

The world-map context menu offers **Navigate here** and **Auto-navigate here**. Both show a 3D route in the world and Earth maps and a circular terrain scan with a white wavefront and cyan contours. Auto-navigation steers the player or a controlled mount. Press the sprint key during ground navigation to request sprinting. When already gliding with an elytra, auto-navigation steers toward the destination and can use firework rockets held in either hand. The HUD shows the distance to the destination. Press Escape to clear navigation, or double-press or hold a movement key to cancel auto-navigation.

![Following the route through a village with shaders enabled](publishing/curseforge/gallery/screenshots/14-shader-route.png)

Client scripts with Java interop can configure subsequent scans with `TerrainScan.setProfile`. The arguments are the burst, travel and fade durations in ticks, the radius at the end of each phase in blocks, the contour spacing in blocks, and the full sector angle in degrees.

```js
const TerrainScan = Java.type('io.github.kltyton.xaeroearth.client.render.navigation.TerrainScan');
TerrainScan.setProfile(4, 24, 10, 5, 28, 36, 1.45, 360);
```

With a CompanionCall build that provides its map API, the world map shows controllable companions tracked by the client in the current dimension. Click a portrait to select it, Shift-click to change the selection, or Shift-drag on the map to select companions in a rectangle. Click mapped ground to send up to 32 selected companions there. CompanionCall authorizes and moves the companions on the server. The integration applies to the eight shared Minecraft and loader targets. Forge 1.18.2 and 1.19.2 have player navigation only.

### Version 0.1.6

| Minecraft | Loader | Java | Download |
| --- | --- | --- | --- |
| 1.18.2 | Forge | 17 | [forge-1.18.2](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.4%2Bhotfix/xaero-world-map-earth-forge-1.18.2-0.1.4%2Bhotfix.jar) |
| 1.19.2 | Forge | 17 | [forge-1.19.2](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.4%2Bhotfix/xaero-world-map-earth-forge-1.19.2-0.1.4%2Bhotfix.jar) |
| 1.20.1 | Forge | 17 | [forge-1.20.1](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.6/xaero-world-map-earth-forge-1.20.1-0.1.6.jar) |
| 1.20.1 | Fabric | 17 | [fabric-1.20.1](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.6/xaero-world-map-earth-fabric-1.20.1-0.1.6.jar) |
| 1.21.1 | Fabric | 21 | [fabric-1.21.1](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.6/xaero-world-map-earth-fabric-1.21.1-0.1.6.jar) |
| 1.21.1 | NeoForge | 21 | [neoforge-1.21.1](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.6/xaero-world-map-earth-neoforge-1.21.1-0.1.6.jar) |
| 26.1.2 | Fabric | 25 | [fabric-26.1.2](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.6/xaero-world-map-earth-fabric-26.1.2-0.1.6.jar) |
| 26.1.2 | NeoForge | 25 | [neoforge-26.1.2](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.6/xaero-world-map-earth-neoforge-26.1.2-0.1.6.jar) |
| 26.2 | NeoForge | 25 | [neoforge-26.2](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.6/xaero-world-map-earth-neoforge-26.2-0.1.6.jar) |
| 26.2 | Fabric | 25 | [fabric-26.2](https://github.com/kltyton/XaeroWorldMapEarth/releases/download/v0.1.6/xaero-world-map-earth-fabric-26.2-0.1.6.jar) |

## Features

| Feature | Description |
| --- | --- |
| 3D terrain | Terrain and buildings use Minecraft block models and your resource-pack textures. Distant areas use Xaero's recorded colors and heights, with details updated as models load. |
| Three camera views | Isometric, top-down and street views, with rotation, zoom and a freely movable street-view camera. |
| Ore-style interface | Map controls, settings pages, dropdowns, sliders and menus use Ore-McUI styling. |
| Waypoints | Create, edit and delete waypoints through Xaero's existing menus. |
| Player and entity markers | Player heads use current skins and stay bright in caves. Optional Minimap integration displays permitted loaded entities as models. |
| Worlds and caves | Browse Xaero's worlds, dimensions and cave layers using your existing map data. |
| Theme toggle | Switch between Earth and Xaero's original interface through the theme setting. |

![Street view among cherry trees and sunflowers](publishing/curseforge/gallery/screenshots/03-street.png)

## Controls

| Action | Input |
| --- | --- |
| Open the map | Xaero's World Map key, `M` by default |
| Pan in isometric or top-down view | Left-drag |
| Rotate in isometric view | Middle-drag |
| Reset the isometric view angle | Double-click the Isometric view button |
| Zoom | Mouse wheel |
| Change view | View buttons at the bottom of the map |
| Turn the street-view camera | Left- or middle-drag |
| Move the street-view camera | `WASD`, `Space` to rise, `Shift` to descend |
| Manage waypoints | Xaero's context menus and waypoint interface |

## Building from source

The project uses [KltytonTemple 1.6.0](https://github.com/kltyton/KltytonTemple/tree/3cfe9ad791c8939d0efc51c7771aef4830f160c2). Each directory under `targets/` is an independent Gradle project with its own Wrapper, Java toolchain and `:common` module. Shared map state, cameras, tile processing, column encoding and UI state live in `common/src/main`; native Minecraft and loader API adapters live in `common/src/compat`. Each target selects its compatibility profiles through `temple_compatibility`.

Use the Java version listed above. Gradle resolves the pinned [KltytonUI](https://github.com/kltyton/KltytonUI) release for the selected target from Sighs Maven.

```mermaid
flowchart LR
    Main[common/src/main] --> Common[:common module]
    Compat[common/src/compat] --> Common
    SDK[Target Minecraft and Loader SDK] --> Common
    Common --> Targets[Eight maintained targets]
    Common --> Models[IDE source root models]
    Models --> IDE[Matching source root SDKs]
    Root[Root Gradle tasks] --> Targets
    Targets --> Jars[Release JARs]
```

KltytonUI provides block-model baking, chunk mesh drawing, and the UI runtime. This addon owns map cameras, world and dimension sessions, tile caches, map surfaces, entity models, and player portrait indicators.

For example, on Windows:

```powershell
cd targets/neoforge-26.2
.\gradlew.bat assemble --no-daemon
```

On Linux or macOS, use `./gradlew` with the same arguments. Release JARs are written to the target's `build/libs/` directory. Earth 26.1.2 targets use the matching KUI 26.1 target.

The root Gradle project provides `listTargets`, `select_<target>`, `build_<target>`, `assemble_<target>` and `assembleAllTargets`. Task suffixes replace hyphens and dots with underscores, for example `assemble_neoforge_26_2`. Pass each local UI JAR as `-PkuiJar.<target>=<path>` when invoking the root controller. `verifyAllDistributions` inspects recorded release JARs without rebuilding them.

All target tasks beginning with `publish` verify the production JAR before publishing. The project keeps its KUI path forwarding, client-only metadata and bundled-library checks. `createProject` offers Groovy and Kotlin DSL; this project continues to use `temple_build_dsl=groovy`.

Import the root project in IDEA with the KltytonTemple extension to link all eight maintained targets. Selection controls the root task aliases and the SDK used to edit shared `common` sources. With extension 1.6.0, reload all target Gradle models to assign the other compatibility directories to matching SDK modules. The extension keeps matching Gradle JDKs and removes associations for deleted targets. Each physical source or resource directory has one owner. Schema 2 source models include build input fingerprints and the production source inventory; `verifySourceLayout` checks them without rebuilding or synchronizing. The models use the actual target directory IDs and remain under `common/.gradle/contexts`.

Both project creation forms offer a default editing target from the selected matrix. Existing projects keep their root `temple_default_target` and any local `.temple/active-target` selection.

Use the same Maven configuration for IDE imports and task buttons. Use `-PkuiJar` to explicitly select a matching local build.

## Credits and license

Developed by [kltyton](https://github.com/kltyton). Earth is licensed under [MIT](LICENSE).

- [Xaero's World Map](https://www.curseforge.com/minecraft/mc-mods/xaeros-world-map), XaeroLib and Xaero's Minimap by Xaero96.
- [KltytonUI](https://github.com/kltyton/KltytonUI) by kltyton, based on ApricityUI by Tower of Sighs and contributors, licensed under LGPL-2.1.
- NeonJS and its third-party components, documented in the bundled library notices.
- OreUI / mcui-oreui and Vue contributors.
- [KltytonTemple](buildSrc/LICENSE) build tooling, licensed under MIT.

Bundled-library licenses and source links are listed in [Third-party notices](licenses/NOTICE.md).
