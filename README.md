# HoeLand · 木锄圈地

用一把木锄点选两个对角方块，就能保护一整块三维空间。玩家在 `/home` 里管理领地、邀请朋友、设置访客权限和传送落点。服主用 `/homeadmin` 调整个人上限或处理领地纠纷。

**2.0.0 Beta 6** · Minecraft Java 版 · Paper / Spigot 插件 · Fabric 1.21.10 · 可选客户端界面

[下载 Beta 6](https://github.com/943313816xjr-hue/HoeLand/releases/tag/v2.0.0-beta.6) · [完整使用手册](docs/guide.md) · [编译和测试](docs/build.md) · [UI 打包工具包](ui-kit/使用说明.md)

![Paper 服务器上的 HoeLand 分栏界面，左侧选择领地，右侧设置传送、权限和规则](docs/screenshots/home.png)

## 先选对下载文件

多人游戏的领地保护由服务器执行。**玩家可以不安装 HoeLand**，照常使用六行容器菜单。想要上图的分栏界面，再选装客户端模组。服务器上的其他模组可能另有加入要求。

| 你的场景 | 下载 | 放在哪里 |
| --- | --- | --- |
| 运营 Paper 或 Spigot 服务器 | [插件 JAR](https://github.com/943313816xjr-hue/HoeLand/releases/download/v2.0.0-beta.6/HoeLand-2.0.0-beta.6.jar) | 服务器的 `plugins/` |
| Fabric 1.21.10 单机、局域网房主或专用服务器 | [Fabric 完整版 JAR](https://github.com/943313816xjr-hue/HoeLand/releases/download/v2.0.0-beta.6/HoeLand-Fabric-1.21.10-2.0.0-beta.6.jar) | 运行世界的实例下的 `mods/` |
| 连接已有 HoeLand 服务器，只想加分栏界面 | [Fabric 1.21.10 纯 UI JAR](https://github.com/943313816xjr-hue/HoeLand/releases/download/v2.0.0-beta.6/HoeLand-UI-Fabric-1.21.10-beta.6.jar) | 玩家客户端的 `mods/` |
| 想为其他游戏版本适配 UI | [UI 工具包 ZIP](https://github.com/943313816xjr-hue/HoeLand/releases/download/v2.0.0-beta.6/HoeLand-UI-Kit-Beta6.zip) | 解压为开发工程，或交给编程助手 |

> **同一实例里，Fabric 完整版和纯 UI 二选一。** 完整版已经带有界面，纯 UI 只负责连接已有服务端。工具包和 GitHub 自动生成的 Source code 压缩包用于开发，请勿放进 `mods/` 或 `plugins/`。

### 已验证的版本

| 组件 | 验证范围 |
| --- | --- |
| 插件 | Paper 1.21.10 build 130 直连实测。目标范围为 1.13.2 至 1.21.x，另在五个 Spigot API 版本做了模拟测试，详见[测试说明](docs/build.md) |
| Fabric 完整版 | Minecraft 1.21.10，Java 21+。单机和本机联机测试使用 Loader 0.20.1、Fabric API 0.138.4+1.21.10 |
| 纯 UI | Fabric 1.21.10 客户端连接 Paper 1.21.10，有独立的客户端入口。其他游戏版本须另行移植 |

## 安装教程

### Paper / Spigot 服主

1. 正常停服，备份世界、旧插件和 `plugins/HoeLand/`。将旧版 HoeLand JAR 移出 `plugins/`，保留数据目录。
2. 把 `HoeLand-2.0.0-beta.6.jar` 放进服务器根目录下的 `plugins/`，启动服务器。检查控制台是否出现「已加载 … 块领地」。
3. 打开自动生成的 [config.yml](server/src/main/resources/config.yml) 对照默认配置。首次体验可保持默认值，修改配置后重启。
4. 进服输入 `/home`。普通玩家默认拥有 `hoeland.claim`。管理员使用 `hoeland.admin`，默认授予 OP。若其他插件已占用 `/home`，先用 `/hoeland:home` 排查，再调整命令冲突。
5. 用普通账号测试权限。管理员可以绕过领地保护，用 OP 测试开箱可能看不出访客限制。

### Fabric 单机或服务器

1. 在要运行世界的实例安装 Minecraft Java 版 **1.21.10**、[Fabric Loader](https://fabricmc.net/use/) 和匹配 1.21.10 的 [Fabric API](https://modrinth.com/mod/fabric-api)。使用 Java 21 或更高版本。
2. 退出游戏或停服，把 Fabric API 和 `HoeLand-Fabric-1.21.10-2.0.0-beta.6.jar` 放入该实例的 `mods/`。HMCL 启用版本隔离时，从对应版本打开游戏目录。
3. 启动游戏并进入世界，或启动专用服务器。检查日志中的 `[HoeLand] READY`，然后用 `/home` 试开菜单。
4. 配置位于 `config/hoeland.json`，参考[默认配置](fabric/src/main/resources/hoeland-defaults.json)。权限等级 2 及以上或 `extra-admins` 内列出的玩家 UUID 可使用管理后台。

### 加入服务器的玩家

1. 先确认服务器已安装 HoeLand。直接输入 `/home` 即可使用原版菜单。
2. 如果要使用左右分栏和改名弹窗，在客户端安装匹配版本的 Fabric Loader、Fabric API 和纯 UI JAR，重启游戏。已有完整版的玩家可跳过这一步。
3. 连接服务器后再次输入 `/home`。若仍显示原版菜单，检查启动器选中的版本、使用的 `mods/` 目录和命令归属。

## 第一次圈地

1. 主手拿木锄，**左键**点击领地的一个角。默认在 120 秒内用**右键**点击空间对角的方块。校验通过就会自动保存。潜行时仍可用木锄耕地。
2. 两个端点都计入范围。例如从 `(10, 64, 10)` 到 `(19, 69, 19)` 得到 **10 × 6 × 10 = 600 格**。两个点处于同一高度时只保护一层。
3. 输入 `/home`，选中领地，点击「显示边界」。成功后菜单会关闭，粒子默认持续 12 秒。大领地请靠近边线查看。
4. 在领地内找一块脚下有支撑、头顶有空间的地面，点「设置落点」。以后选择「传送回领地」并确认即可返回。落点不安全时会尝试附近位置，找不到安全位置时取消传送。

选错第一点可以在首页点「取消选点」。刚刚完成的圈地可以在本次在线的 60 秒内通过「撤销圈地」确认撤销。它不能恢复已经删除的领地。

## 界面和权限

| 操作 | 入口与效果 |
| --- | --- |
| 选领地 | 左侧每页 5 块。点卡片切换，绿色羊毛标记当前项。悬停查看完整名称和编号 |
| 改名 | 点目标卡片右下的命名牌，输入 1–12 个字符。按 Enter 核对，确认后保存。Esc 取消。已命名领地可以恢复默认名 |
| 删除 | 右上红叉只操作所在行。确认前检查世界、坐标和编号。方块保留，领地保护、授权、规则与落点随记录移除 |
| 邀请朋友 | 「信任玩家」中添加在线玩家，再逐项授权。新成员默认没有权限 |
| 陌生玩家 | 「访客权限」底部可锁定陌生玩家右键。开启时，单独允许开箱也不会放行右键操作 |
| 环境规则 | 每块领地独立控制 PVP、怪物生成、爆炸破坏、火焰蔓延、方块烧毁、外部液体流入和怪物改动方块 |

**只让朋友开箱**　添加这位玩家并单独开启「开箱与存取」，其他项目保持关闭。拆除容器还需要破坏权限。访客右键总锁对已信任成员不生效。工作台、床等归入「其他交互」，门、开关和桶各有独立权限。

| 改名弹窗 | 二次确认 |
| --- | --- |
| ![当前名称、输入框和实时字数](ui-kit/reference/screens/插件服改名弹窗.png) | ![核对新旧名称，点击确认改名](ui-kit/reference/screens/确认改名.png) |

在 Beta 6 插件服，支持 `hoeland:rename_v1` 的客户端通过专用通道提交名称。没有安装客户端模组或使用旧版时，等待聊天提示后按 T，60 秒内输入新名或「取消」。超时后聊天恢复正常。Fabric 服的原版菜单使用虚拟铁砧，修改文字后点击右侧纸张预览，不消耗经验。

## 管理员后台

输入 `/homeadmin`，选中玩家，再点击要修改的上限。用数字键盘输入，提交并核对。支持为单个玩家恢复某项或全部默认值。玩家列表包含在线玩家、已拥有领地或保存过个人上限的离线玩家。

![测试账号的个人数量、边长、体积上限和恢复默认按钮](ui-kit/reference/screens/管理玩家.png)

| 条件 | 全局初始值 | 个人可设范围 |
| --- | ---: | ---: |
| 领地数量 | 5 | 0–9,999 |
| 长、宽、高各自的上限 | 128 格 | 1–512 格 |
| 单块领地体积 | 262,144 格 | 1–134,217,728 格 |

三项须同时满足。数量设为 0 可暂停该玩家新建领地。下调上限不影响已存在的领地。处理争议时，点击「查看领地」，核对领主、编号和坐标后再确认删除。管理员操作会记入服务器日志。

## 备份、升级和排错

| 平台 | 配置 | 领地数据 |
| --- | --- | --- |
| Paper / Spigot | `plugins/HoeLand/config.yml` | `plugins/HoeLand/claims/` |
| Fabric | `config/hoeland.json` | 每个世界目录下的 `hoeland/claims/` |

备份整个领地目录，包含 `player-limits.properties`。换版本前先停服或退出游戏，保留旧 JAR 和配置副本。两端的领地文件格式不同，不能直接互换。回退前请另存升级后新增的数据。

- **能开菜单却没有保护**　检查 `protection`、`allowed-worlds`、维度和领地的高度范围。确认测试账号没有管理员绕过权限。
- **看不到粒子**　确认 `particles.enabled` 开启、人在相同维度、离边界足够近，并检查游戏粒子设置。
- **无法传送**　检查领地是否只圈了一层、目标世界是否已加载，以及脚下和头顶是否安全。
- **弹窗退回聊天**　核对插件与客户端版本。使用代理时检查 `hoeland:rename_v1` 的声明和消息能否转发。
- **担心自动化设备绕过限制**　访客权限主要管玩家操作，自动漏斗、其他插件或模组直接修改世界的行为可能不在覆盖范围。正式开放前请用自己的整合环境测试。

## 源码与 UI 移植

| 目录 | 内容 |
| --- | --- |
| [server](server/) | Bukkit 插件源码、默认配置、构建脚本和模拟测试 |
| [fabric](fabric/) | Fabric 完整版，含服务端保护逻辑、客户端 UI 和虚拟铁砧 |
| [ui-kit](ui-kit/) | 独立 UI 工程、AI 打包提示词、截图和只读协议参考 |
| [tests/fabric](tests/fabric/) | 隔离测试用的客户端探针源码，禁止放入生产环境 |

需要更新 UI 时，下载 [UI 工具包](https://github.com/943313816xjr-hue/HoeLand/releases/download/v2.0.0-beta.6/HoeLand-UI-Kit-Beta6.zip)，将它和下面的请求一起交给能运行终端的编程助手。把版本改成你的实际目标。

> 按附件中的《打包提示词.md》和《协议与验收.md》，为 Minecraft Java 版 1.21.10 构建 Fabric 纯客户端 UI，保持兼容 HoeLand Beta 6。请交付可安装的 JAR、可复建源码、依赖清单和实测结果。

[移植提示词](ui-kit/打包提示词.md) · [槽位与通信协议](ui-kit/协议与验收.md) · [本地构建](docs/build.md) · [Beta 6 更新说明](docs/release.md)
