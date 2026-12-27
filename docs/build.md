# 构建、校验和复测

[返回首页](../README.md) · [安装与玩法](guide.md) · [客户端协议](../ui-kit/协议与验收.md)

本文命令从仓库根目录执行。插件、Fabric 完整版、纯客户端 UI 分别构建，允许只构建其中一项。请在测试实例中验证，正式服升级前备份世界和领地。

## Paper / Spigot 插件

需要 JDK 17 或更高版本。编译目标为 Java 8 字节码。实际开服用对应 Minecraft 版本所需的 Java。

macOS 或 Linux 需要 curl 和 sha256sum 或 shasum。

```sh
sh server/build.sh
```

Windows PowerShell 可以运行

```powershell
.\server\build.ps1
```

脚本会下载并校验固定的 Spigot 1.13.2 API，在本地编译并运行 Checks 和 InventorySmoke。输出为 `server/build/HoeLand-2.0.0-beta.6.jar`。不要把同目录下的 Spigot API JAR 放入插件目录。

## Fabric 完整版和纯客户端 UI

本项目使用本机已安装的 Fabric 游戏依赖。当前脚本针对 **Minecraft 1.21.10、Fabric Loader 0.20.1、Yarn 1.21.10+build.3**。准备 Python 3.9+、JDK 21+、curl 和匹配版本的 Fabric API。运行一次目标实例，退出游戏后确认目录中有 `.fabric/remappedJars/` 和 `.fabric/processedMods/`。若启动器没有生成对应缓存，需先适配构建脚本。

下面用 macOS 的 HMCL 默认位置举例。使用其他启动器时请替换实例和 libraries 的路径。建议使用绝对路径。

```sh
ROOT="$HOME/Library/Application Support/hmcl/.minecraft"
INSTANCE="$ROOT/versions/1.21.10-Fabric"
python3 fabric/build.py "$INSTANCE" "$ROOT/libraries"
python3 ui-kit/ui/build.py "$INSTANCE" "$ROOT/libraries"
```

两个脚本都会校验工具下载、编译源码并执行命名空间转换。成品在各自的 `build/` 下。不要分发 `build/dependencies/` 里的中间产物或游戏依赖。

| 文件 | 用途 |
| --- | --- |
| `fabric/build/HoeLand-Fabric-1.21.10-2.0.0-beta.6.jar` | 完整版，含服务端逻辑与客户端 UI |
| `ui-kit/ui/build/HoeLand-UI-Fabric-1.21.10-2.0.0-beta.6+ui.1.jar` | 纯客户端，模组 ID 为 `hoeland_ui` |

纯 UI 的发布文件名简写为 `HoeLand-UI-Fabric-1.21.10-beta.6.jar`，内部版本为 `2.0.0-beta.6+ui.1`。同一个实例不要再装完整模组 `hoeland`。两个客户端共用界面代码，提交 UI 修改时同时更新工具包副本。重新打包工具包和检查二者是否同步可运行

```sh
python3 tools/package_ui.py
```

## 校验下载

从同一 Release 下载 `SHA256SUMS.txt`。在下载目录运行下列命令之一，把输出与校验文件中同名文件的值比较。若下载了所有附件，Linux 也可运行 `sha256sum -c SHA256SUMS.txt`。

```sh
shasum -a 256 HoeLand-2.0.0-beta.6.jar
```

```powershell
Get-FileHash .\HoeLand-2.0.0-beta.6.jar -Algorithm SHA256
```

## 验证记录与边界

| 测试环境 | 覆盖内容 |
| --- | --- |
| Spigot API 1.13.2、1.16.5、1.20.4、1.21.8、1.21.11 | 模拟圈地、权限、传送、存储、限额和后台。1.13.2 还覆盖同窗口菜单、聊天输入、弹窗会话、失效请求和错误编码 |
| Paper 1.21.10 build 130，本机隔离服 | 无 HoeLand 客户端走聊天输入、取消与保存。Beta 5 走旧流程。Beta 6 完整版与独立 UI 分别通过同窗口改名、重名重试、确认、取消、中文输入和选中目标行检查 |
| Fabric 1.21.10 | 独立存档测试改名、恢复、权限、落点和管理员操作。另有未装 HoeLand 的测试客户端连接 Fabric 房主，验证原版菜单和虚拟铁砧 |

未覆盖全部 Spigot/Paper 实服版本、其他整合包、跨维度传送或代理网络。API 模拟通过不等同于在每个服务端版本上实际联机验证。

### 手动复测

1. 在隔离服用普通玩家 A 建两块领地，用玩家 B 验证未授权的开箱、破坏、放置和右键限制。给 B 单独开放存取后，确认仍不能拆箱。
2. 选中第一块，点第二块命名牌，先输入已有名字，再改用新名字。确认只有第二块变更。分别检查取消、Esc、快速连点和重进游戏后的保存结果。
3. 用不带 HoeLand 的玩家重复改名，确认 Paper 使用聊天，Fabric 使用虚拟铁砧。自定义名称不得作为普通公屏消息广播。
4. 用管理员调整 A 的数量和边长上限。确认老领地仍然存在，新建时按新值校验。删除测试仅对隔离存档执行。

[测试探针](../tests/fabric/) 记录了开发时使用的客户端交互。它们依赖预设存档、测试账号和独立的测试模组入口。两个 Host 类分别用于 Paper 和单机，应分开编译。探针会自动点击和输入，请勿放入日常游戏或生产服。
