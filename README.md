# OpenTV Launcher · 云湾版

OpenTV Launcher 是一款用遥控器操作的 Android TV 桌面，最初为小米电视 4A（Android 6.0.1、1080p）开发，最低支持 Android 6.0（API 23）。云湾版采用蓝白玻璃风格，左侧是常用入口，右侧是应用宫格。

**想体验云湾版？** 请从 `main` 构建 APK。[GitHub Releases](https://github.com/chinalazi/open-tv-launcher/releases) 中的 `v1.8.2` 早于云湾版合并。两者的版本号相同，仅凭版本号无法区分界面。

## 遥控器操作

| 想做什么 | 操作 |
| --- | --- |
| 切换导航和应用 | 在左侧按 ↑ ↓ 选择「网络连接」「分类管理」「全部应用」或「设置」。按 → 进入宫格，在第一列按 ← 返回导航。 |
| 打开应用 | 用方向键选中磁贴，按确认键启动。返回桌面时会尽量恢复上次选中的应用。 |
| 查找首页以外的应用 | 打开「全部应用」，按四列浏览。第三方应用排在系统应用前面，组内按名称排序。 |
| 整理应用 | 在首页长按磁贴，选择「移动到其他分类」或「在桌面隐藏」。隐藏会保留已安装的应用。 |
| 恢复隐藏的应用 | 从「分类管理」或「设置 → 桌面与分类」进入管理页，找到应用并选「恢复显示」。这里也可以新建、重命名、排序和删除分类。 |

首页优先显示第三方应用，空位由系统应用补齐，最多显示 12 个。6 个以内排成一行，更多时分两行。安装、卸载或更新应用后，桌面会自动刷新。

### 设置与校时

- 「设置」可打开 Wi-Fi 与网络、蓝牙与遥控器、画面与声音、应用管理等页面。不同电视提供的系统入口有所不同，「画面与声音」会标明当前固件支持的选项。
- 如果电视时间不准，进入「设置 → 日期与时间」，选「同步阿里时间」向 `ntp.aliyun.com` 校时。校准只影响桌面时钟，系统时间保持不变。选「跟随系统」即可清除偏移。

## 获取 APK

### 从 main 构建云湾版

准备 JDK 17 和 Android SDK Platform 34，配置 Android SDK 路径。在电脑上执行以下命令。

```bash
git clone --branch main https://github.com/chinalazi/open-tv-launcher.git
cd open-tv-launcher
bash gradlew :app:assembleDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。仅体验云湾版时无需配置发布签名。

### 使用已发布版本

从 [Releases](https://github.com/chinalazi/open-tv-launcher/releases) 选择对应版本的 APK。普通推送触发的 [构建工作流](.github/workflows/build-apk.yml) 会运行单元测试、Lint 和 Debug 构建。发布签名包需要维护者在 `main` 手动运行工作流，产物会出现在 Releases。

## 安装到电视

先保留原桌面，确认 OpenTV 能启动、遥控器可用、按 Home 能正常返回后，再决定是否更改默认桌面。调试包和发布包使用不同签名，无法相互覆盖。若需卸载旧包，请先恢复可用的原桌面，卸载会清除应用数据。

下面使用仓库内的 [Python 部署脚本](deploy/deploy.py)，无需单独安装 adb。让电脑和电视接入同一可信局域网，在电视开发者选项中开启调试并允许网络 ADB 连接。示例使用默认端口 5555，请把示例 IP 换成电视地址。首次连接时在电视上确认授权。

```bash
python3 -m pip install -r deploy/requirements.txt
TV_IP=192.168.1.50
python3 deploy/deploy.py --host "$TV_IP" --probe
python3 deploy/deploy.py --host "$TV_IP" --install app/build/outputs/apk/debug/app-debug.apk
```

安装下载的发布包时，将 `--install` 后的路径换成实际 APK 路径。检查电视返回的安装结果，确认成功后再尝试设为默认桌面。

```bash
python3 deploy/deploy.py --host "$TV_IP" --set-home
```

按遥控器 Home 键验证。如果固件不支持该命令，可在系统提供的桌面选择器中选择 OpenTV Launcher。完成后关闭网络调试。

### 小米电视 4A 恢复原桌面

如果曾停用原桌面，先用 `--list-stock` 核对包名。下面以 `com.mitv.tvhome` 为例，部分机型使用 `com.mitv.tvhome.atv`。恢复后按 Home 键，按系统提示选择原桌面。

```bash
python3 deploy/deploy.py --host "$TV_IP" --list-stock
python3 deploy/deploy.py --host "$TV_IP" --restore-stock com.mitv.tvhome
```

## 开发与发布

- [界面与导航](app/src/main/java/com/openlauncher/tv/ui/) 包含首页、全部应用、设置和共用页头。[数据层](app/src/main/java/com/openlauncher/tv/data/) 负责应用扫描、分类与 Room 存储。
- 没有 Android SDK 时可运行 `python3 tools/verify_static.py` 做静态检查。完整检查使用 `bash gradlew :app:testDebugUnitTest :app:lint :app:assembleDebug`。
- 本地发布构建使用 `bash gradlew :app:assembleRelease`，输出为 `app/build/outputs/apk/release/app-release.apk`。通过环境变量或未跟踪的 `local.properties` 设置 `OPENTV_STORE_FILE`（仓库外的 PKCS12 文件，别名 `opentv`）、`OPENTV_STORE_PASSWORD` 和 `OPENTV_KEY_PASSWORD`。环境变量优先。
- GitHub Actions 发布需要在 Secrets 中配置 `OPENTV_STORE_BASE64` 和上述两个密码。发布前确认版本标签尚未使用。请勿提交签名文件或密码，历史中曾公开的旧签名材料应视为已泄露。

## 协议

MIT。AndroidX 组件遵循 Apache-2.0。
