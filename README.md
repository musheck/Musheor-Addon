<div align="center">
    <img src="common/src/main/resources/assets/template/icon.png" width="150" alt="Musheor logo">
    <h1>Musheor</h1>
    <p>
        A free, open-source <a href="https://meteorclient.com/">Meteor Client</a> addon for Minecraft 1.21+,
        <br>built around 2b2t highway building, elytra travel, and utility automation.
    </p>
</div>

<div align="center">
    <a href="https://www.minecraft.net/"><img alt="Minecraft" src="https://img.shields.io/badge/minecraft-1.21.4%20|%201.21.5%20|%201.21.8%20|%201.21.11%20|%2026.2%20|%2026.3-green"></a>
    <a href="https://github.com/musheck/musheor-addon/releases"><img alt="GitHub Downloads" src="https://img.shields.io/github/downloads/musheck/musheor-addon/total"></a>
    <a href="https://discord.gg/musheor"><img alt="Discord" src="https://img.shields.io/discord/1467874501789225182?logo=discord&logoColor=white"></a>
    <a href="https://github.com/musheck/musheor-addon/actions/workflows/dev_build.yml"><img alt="Build" src="https://img.shields.io/github/actions/workflow/status/musheck/musheor-addon/dev_build.yml?logo=gradle"></a>
    <a href="https://github.com/musheck/musheor-addon/graphs/contributors"><img alt="GitHub Contributors" src="https://img.shields.io/github/contributors/musheck/musheor-addon"></a>
    <a href="https://github.com/musheck/musheor-addon/stargazers"><img alt="GitHub Stars" src="https://img.shields.io/github/stars/musheck/musheor-addon"></a>
    <a href="LICENSE"><img alt="License" src="https://img.shields.io/github/license/musheck/musheor-addon?logo=gnu"></a>
    <br>
    <p>
    <a href="https://github.com/musheck/musheor-addon/releases/latest"><img alt="Download the latest Musheor release" src="https://img.shields.io/badge/Download-latest%20release-c845ff?style=for-the-badge&logo=github"></a>
    </p>
    <p>
    <a href="https://discord.gg/musheor"><img src="https://invidget.switchblade.xyz/musheor" alt="Join the Musheor Discord"></a>
    </p>
</div>

-----

## Features
- **Building & mining**: HighwayBuilder, kek-printer, kek-nuker, KekMine, kek-place, grim-scaffold, ice-rail-builder, source-filler, auto-portal
- **Movement & elytra**: kek-fly, kek-bounce, elytra-tweakz, kekpoint-follower, no-jump-delay
- **Inventory**: inventory-manager, rekit, container-tweaks, hotbar-replenish, refill, inv-cleaner, obi-farmer, pickup-item
- **Utility**: dispatcher, axis-viewer, kek-tags, coord-hider, portal-spawn-esp, portal-skip-detection, logout-goal, anti-cheat, anti-interact, tp-request, message-interact, auto-breeder
- **HUD**: packet-limits, stats-viewer, dimensional-position
- **Commands**: `.tp`, `.find`, `.countItems`, `.rc`, `.kit`, `.erc`, `.xaero`, `.itemid`, `.pearlstore`, `.folder`, `.execute`

Every module and setting has a description in Meteor's GUI.

## Installation
1. Install [Fabric Loader](https://fabricmc.net/use/) and [Meteor Client](https://meteorclient.com/) for your Minecraft version.
2. Download the Musheor jar for the same Minecraft version (or [build it yourself](#building)).
3. Put the jar in your `.minecraft/mods` folder.

Litematica, Baritone and Xaero's Minimap / World Map are optional. The modules that use them only work when they're installed.

# Development
### Requirements
- JDK 25 (the 1.21.x jars are still compiled for Java 21)

You don't need to install Gradle. The included wrapper downloads the right version.

To just build it, clone this repository directly:

```sh
git clone https://github.com/musheck/musheor-addon.git
```

### Open in your IDE
In IntelliJ IDEA, open the project folder and let it import as a Gradle project. The first import downloads Minecraft, the mappings and the dependencies, so it takes a while.

### Project layout
| Path                | Contents                                                                                   |
|---------------------|--------------------------------------------------------------------------------------------|
| `common/`           | Shared source code and resources. Every version module compiles these.                     |
| `v1_21_x/`          | Per-version module: version-specific code, access wideners, `gradle.properties` and `libs/`. |
| `v1_21_x/libs/`     | Local compile-time jars (Litematica, malilib, XaeroPlus, ...).                              |

`common` is not built on its own. It compiles against 1.21.4 so the IDE can resolve symbols. When code differs between Minecraft versions, put it behind `VersionHelper` (in `common/.../compat`), with one `VersionHelperImpl` in each version module.

### Building
```sh
./gradlew buildAll        # every supported Minecraft version
./gradlew build1_21_4     # one version (also build1_21_5, build1_21_8, build1_21_11)
```

The jars are written to `build/libs/public/`.

### Running a dev client
```sh
./gradlew :v1_21_4:runClient
```

This starts Minecraft with Meteor, Baritone and Musheor loaded. Each version runs from its own folder (for example `v1_21_4/run/1.21.4/`). To test a module that needs an optional mod such as Litematica, put that mod's jar in the `mods/` folder there. Every `run/` folder is gitignored.

Gradle also generates IDE run configurations named `Minecraft Client (<version>)`.

### Minecraft 26.2 and 26.3
`./gradlew buildAll` builds these too (`./gradlew build26_2`, `build26_3` for one). 26.x ships unobfuscated, so these versions use Mojang names and can't share sources with the Yarn-based 1.21.x modules:

| Path              | Contents                                                   |
|-------------------|------------------------------------------------------------|
| `common_mojang/`  | Source code and resources shared by 26.2 and 26.3.         |
| `v26_2/`, `v26_3/`| Per-version module: `VersionHelperImpl` and `libs/`.       |
| `gradle/mojang.gradle` | Build logic shared by the 26.x modules.               |

A change to `common/` does not reach 26.x on its own and has to be applied in `common_mojang/` too. Plus builds are not set up for 26.x.

## Contributing
Bug reports and pull requests are welcome. If you send a PR, build it for every version first (`./gradlew buildAll`), and say which Minecraft versions you tested on.

## Credits
- **axis-viewer** is based on the axis viewer from [HIGTools](https://github.com/RedCarlos26/HIGTools) by RedCarlos26 (GPL-3.0).

## License
Musheor is free software, licensed under the [GNU General Public License v3.0 or later](LICENSE).
