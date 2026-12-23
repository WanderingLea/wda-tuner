<div align="center">

# WDA Spawner Tuner (`wda-tuner`)

**纯服务端 When Dungeons Arise 刷怪笼密度削减与 Quark 怪物盒安全转换器 / Server-side WDA spawner tuner & safe Quark Monster Box converter**

**简体中文** | [English](#english)

[![Release](https://img.shields.io/github/v/release/WanderingLea/wda-tuner?include_prereleases&style=flat-square&logo=github&label=Release&color=0078D7)](https://github.com/WanderingLea/wda-tuner/releases)
[![License](https://img.shields.io/github/license/WanderingLea/wda-tuner?style=flat-square&logo=gnu&logoColor=white&label=License&color=2D2D2D)](LICENSE)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.20.1-62B47A?style=flat-square&logo=minecraft&logoColor=white)](https://www.minecraft.net/)
[![Loader](https://img.shields.io/badge/Loader-Forge%2047%2B-1F4E79?style=flat-square&logo=curseforge&logoColor=white)](https://files.minecraftforge.net/)

[![When Dungeons Arise](https://img.shields.io/badge/When%20Dungeons%20Arise-1.20.1-D83B01?style=flat-square&logo=curseforge&logoColor=white)](https://www.curseforge.com/minecraft/mc-mods/when-dungeons-arise)
[![Quark (Optional)](https://img.shields.io/badge/Quark%20(Optional)-4.0%2B-008272?style=flat-square&logo=curseforge&logoColor=white)](https://www.curseforge.com/minecraft/mc-mods/quark)
[![Co-developed with Google Gemini](https://img.shields.io/badge/Co--developed%20with-Google%20Gemini-8E75B2?style=flat-square&logo=googlegemini&logoColor=white)](https://github.com/apps/gemini-code-assist)

</div>

---

## 简体中文

面向 **Minecraft 1.20.1 (Forge)** 的 **纯服务端**刷怪笼调优模组，专门针对 **When Dungeons Arise (WDA)** 等超大型地牢结构中“刷怪笼过于密集、无脑刷怪卡服/劝退”的问题，提供**按密度梯度智能削减**与**安全落地式 Quark 怪物盒转换**。

- **当前版本**：`v1.0.0`
- **代码仓库**：[WanderingLea/wda-tuner](https://github.com/WanderingLea/wda-tuner)
- **开源协议**：**GNU GPL-3.0-or-later**（[LICENSE](LICENSE)），附第 7 条链接例外（[LINKING-EXCEPTION.md](LINKING-EXCEPTION.md)）
- **贡献者**：[鲤愚 (WanderingLea)](https://github.com/WanderingLea)、[Gemini Code Assist](https://github.com/apps/gemini-code-assist)

### 核心特性

- **按结构体积与密度的梯度削减**
  - 自动统计结构内刷怪笼总数量与结构包围盒体积（`spawners / 10,000 blocks³`）：
    - **小型结构豁免**：刷怪笼总数 ≤ `3`（或体积 ≤ `8000` 且刷怪笼 ≤ `4`）绝不削减，且削减不会低于保底数量
    - **中型过密结构梯度削减**：超过安全密度阈值（默认 `1.2 / 万格`）后按梯度平滑削减，上限默认 `45%`
    - **超大型地牢固定削减**：体积 ≥ `120,000` 格的大型地牢默认削减 `50%` 刷怪笼，显著降低怪物堆叠与服务器 TPS 压力
  - 支持通过 `targetNamespaces` 自定义作用的结构命名空间（默认仅 `dungeons_arise`）
- **安全转换为自定义 NBT 的 Quark 怪物盒（Monster Box）**
  - 对存活下来的 WDA 刷怪笼，按可配置概率（默认 `50%`）转换为一次性触发的 **Quark 怪物盒**，保留地牢原怪物类型与装备 NBT，让探索更有节奏感而不再无限刷怪：
    - **严格空间与生物类型安检**：自动跳过飞行/空中生物（幻翼、烈焰人、恼鬼、恶魂等及全部 `FlyingMob` 子类）、贴墙/悬空位置或周围无足够安全站立点（标准生物 ≥ 2 格、大型生物 ≥ 1 格）的刷怪笼，防止卡墙窒息
    - **自适应单波爆发数量（1–4 只）**：根据生物体型、精英列表（劫掠兽、唤魔者、卫道士、猪灵蛮兵、监守者等）与装备强度分级控制单次刷新数量（重型 `1–2`、中型精英 `2–3`、普通怪 `2–4`）
    - **不破坏原地牢战利品平衡**：通过 Mixin 屏蔽由本模组转换出的怪物盒额外掉落 Quark 战利品
- **持久化防重复处理**：通过世界 `SavedData` 记录已调优结构，区块卸载/重载不重复削减

### 安装与运行环境

- **Minecraft**：`1.20.1`
- **加载器**：Forge `47+`（测试环境 `47.4.28`）
- **生效端**：**纯服务端（Server-only）**，客户端完全无需安装
- **联动模组**：When Dungeons Arise (`dungeons_arise`)；Quark (`quark`) 可选（不装 Quark 时仅执行刷怪笼密度削减）
- 配置文件：`config/wda_tuner-common.toml`

### 从源码构建

需要 **JDK 17** 与本地 Forge 1.20.1 服务端 `libraries` 目录：

```powershell
.\build.ps1 -LibrariesDir "path\to\server\libraries"
```

### 开源协议与致谢

- **开源协议**：本项目遵循 **GNU General Public License v3.0 or later (`GPL-3.0-or-later`)**，详见 [LICENSE](LICENSE)，并附带针对 Minecraft、Forge 及第三方模组运行时链接的 **GPLv3 第 7 条附加许可（[LINKING-EXCEPTION.md](LINKING-EXCEPTION.md)）**。本模组完全独立编写，不依赖或包含 When Dungeons Arise 或 Quark 的任何源码与资源。
- **开发者与贡献者**：[鲤愚 (WanderingLea)](https://github.com/WanderingLea)、[Gemini Code Assist](https://github.com/apps/gemini-code-assist)。
- **致谢**：感谢 When Dungeons Arise、Quark (VazkiiMods) 与 Minecraft Forge 社区。

---

<a id="english"></a>

## English

A **server-side** spawner tuning mod for **Minecraft 1.20.1 (Forge)** targeting **When Dungeons Arise (WDA)** dungeons—combining **density-gradient spawner reduction** with **safe, grounded conversion into custom-NBT Quark Monster Boxes**.

- **Current Version**: `v1.0.0`
- **Repository**: [WanderingLea/wda-tuner](https://github.com/WanderingLea/wda-tuner)
- **License**: **GNU GPL-3.0-or-later** ([LICENSE](LICENSE)) with Section 7 Linking Exception ([LINKING-EXCEPTION.md](LINKING-EXCEPTION.md))
- **Contributors**: [WanderingLea](https://github.com/WanderingLea), [Gemini Code Assist](https://github.com/apps/gemini-code-assist)

### Features

- **Density-Gradient Spawner Reduction**
  - Evaluates each target structure's total piece volume and spawner density (spawners per `10,000 blocks³`):
    - **Small Structure Exemption**: Structures with `<= 3` spawners (or volume `<= 8,000` with `<= 4` spawners) are left untouched, and reductions never drop below the configured floor.
    - **Medium Structure Gradient**: Smoothly ramps removal ratio once density exceeds `safeDensityPer10k` (default `1.2`) up to `maxMediumReduction` (default `45%`).
    - **Large Structure Cap**: Massive structures (`>= 120,000 blocks³`) apply a configurable reduction ratio (default `50%`), easing mob congestion and server TPS load.
  - Configurable `targetNamespaces` (defaults to `["dungeons_arise"]`).
- **Safe Grounded Quark Monster Box Conversion**
  - Converts a configurable fraction (default `50%`) of eligible surviving spawners into one-shot **Quark Monster Boxes** preserving the dungeon's original mob/gear NBT:
    - **Safety Checks**: Keeps aerial/flying mobs (`FlyingMob` subclasses + configurable `flyingEntities`), wall-embedded/floating positions, and cramped spots without enough collision-free standing tiles as standard spawners.
    - **Adaptive Burst Counts (1–4)**: Scales spawn burst size by mob tier—heavy/huge elites (`1–2`), medium geared/elites (`2–3`), normal/light mobs (`2–4`).
    - **No Extra Quark Loot**: Mixin suppresses Quark's bonus Monster Box loot on converted WDA boxes to preserve original dungeon balance.
- **Persistent Tracking**: Stores processed structures in `SavedData` so chunks are never double-tuned on reload.

### Requirements & Installation

- **Minecraft**: `1.20.1`
- **Mod Loader**: Forge `47+` (tested on `47.4.28`)
- **Side**: **Server-only** (`displayTest="IGNORE_ALL_VERSION"`; not required on clients)
- **Target Mods**: When Dungeons Arise (`dungeons_arise`); Quark (`quark`) optional (reduction still works without Quark)
- Config file: `config/wda_tuner-common.toml`

### Building from Source

Requires **JDK 17** and a local Forge 1.20.1 server `libraries` directory:

```powershell
.\build.ps1 -LibrariesDir "path\to\server\libraries"
```

### License & Credits

- **License**: **GNU General Public License v3.0 or later** ([LICENSE](LICENSE)), with an **Additional Permission under GPLv3 Section 7** ([LINKING-EXCEPTION.md](LINKING-EXCEPTION.md)) permitting linking and runtime combination with Minecraft, Minecraft Forge, and independent third-party mods. This mod is an independent work and bundles no third-party source code or assets.
- **Contributors**: [WanderingLea](https://github.com/WanderingLea), [Gemini Code Assist](https://github.com/apps/gemini-code-assist).
