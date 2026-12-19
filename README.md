# ABot for Android

将 **https://app.abot.cc**（abot.cc 的应用页）封装为原生安卓 App 的 WebView 壳工程。

- 官网：https://abot.cc
- 下载页：https://abot.cc/download.html （固定最新版直链：`ABot-latest.apk`，见 Releases）
- 签名包只在 **Releases** 发布，其他渠道均为非官方

## 功能特性

- WebView 加载 app.abot.cc（启动直达应用，不再经过官网首页），支持 JavaScript / localStorage / Cookie（第三方 Cookie 已放行）
- 系统返回键：网页内后退，退无可退才退出
- 下拉刷新（SwipeRefreshLayout）：**只在站点「首页」Tab 开放**（原生监听底部 Tab 的激活状态，报告/播客/关于以及登录页等没有 Tab 栏的页面都不触发）；首页下拉只重拉数据、不整页重载（页面提供 `window.__ABOT_PULL_REFRESH__` 时调用它，否则回退 `reload()`）；需拉过 88dp 才触发；面板滚动中（网页调 `ABot.setPullEnabled(false)`）、播客播放中不触发
- JS Bridge：网页可通过 `window.ABot.getAppVersion()`、`window.ABot.openExternal(url)`、`window.ABot.setPullAllowed(bool)`（页面级：当前视图是否允许下拉）、`window.ABot.setPullEnabled(bool)`（手势级）、`window.ABot.setAudioPlaying(bool)` 调用原生能力
- 文件下载：调用系统 DownloadManager，保存到「下载」目录
- 文件上传：支持 `<input type="file">`（相册 / 文件选择器）
- 站外链接自动用系统浏览器打开；`tel:` / `mailto:` 等交给系统
- 网络异常时展示友好的离线提示页
- 沉浸式状态栏 + 黑底金色启动屏（与 abot.cc 站点风格一致）
- 自适应图标（Android 8+）+ 各分辨率传统图标：银白 AB / ot_、电光蓝胶囊、翡翠绿光标（源文件 `tools/abot_icon.svg`，运行 `python3 tools/make_app_icon.py` 重新生成）
- 支持 Deep Link：`https://abot.cc/...` 与 `https://app.abot.cc/...` 可从外部直接唤起 App

## 下载安装

**推荐直接在官网下载页安装：https://abot.cc/download.html** （自动显示最新版本号与 SHA-256）

**唯一官方下载渠道：本仓库的 [Releases](https://github.com/ajian11/abot-android/releases) 页面。** 其他任何渠道提供的安装包均为非官方，请勿安装。

每个版本附带两个文件：

| 文件 | 说明 |
|---|---|
| `ABot-v0.2.7.apk` | 正式签名安装包，Android 7.0+ |
| `ABot-v0.2.7.apk.sha256` | 文件 SHA-256 校验值 |

### 校验安装包未被篡改

```bash
# 1) 计算哈希，与 Release 页公布的 .sha256 内容一致
sha256sum ABot-v0.2.7.apk

# 2) 核对签名证书指纹（需 Android SDK build-tools），应与下面的官方指纹一致
apksigner verify --print-certs ABot-v0.2.7.apk
```

官方签名证书 SHA-256 指纹：

```
60:DA:FB:1C:51:02:66:AC:0C:F1:90:29:11:13:FC:BE:D0:96:2F:9C:93:9A:22:5D:19:74:CB:0C:7C:83:F5:23
```

安装时若系统提示「签名不一致」或「应用未安装」，说明文件损坏或不是官方包，请回到 Releases 重新下载。

## 本机环境要求（仅方式二 / 三需要）

- Android Studio（Hedgehog 或更新版本）
- JDK 17
- Android SDK 34

## 构建

### 方式一：GitHub Actions 云端编译（推荐，本机无需安装任何东西）

工程已内置 `.github/workflows/build-apk.yml`，步骤：

1. 注册 / 登录 [GitHub](https://github.com)，新建一个仓库（如 `abot-android`，公开发行可设为 Public）
2. 把本目录所有文件（含 `.github` 隐藏目录）上传到仓库并提交到 `main` 分支
3. 按下文「配置签名」把签名密钥存入仓库 **Settings → Secrets and variables → Actions**
4. 推送到 `main` 后 Actions 自动运行「Build APK」（约 3–8 分钟），在该次运行页面底部 **Artifacts** 下载 **ABot-release**，解压得到 `ABot-v<版本号>.apk` 与 `.sha256`
5. **发布新版本**：打一个 `v` 开头的标签（如 `v0.2.7`）并推送，Actions 会自动编译并创建 GitHub Release、附上 APK 与校验文件

```bash
git tag -a v0.2.7 -m "ABot v0.2.7" && git push origin v0.2.7
```

注意 Actions 产物需登录 GitHub 才能下载且 90 天后过期，**对外分发请始终使用 Releases 页面的链接**。也可在 Actions 页点击 **Run workflow** 手动触发。

### 方式二：本机 Android Studio

1. 用 Android Studio 打开本目录（首次会自动下载依赖）
2. 菜单 `Build → Build Bundle(s)/APK(s) → Build APK(s)`
3. 产物位于 `app/build/outputs/apk/debug/app-debug.apk`

### 方式三：本机命令行（不装 Android Studio，只装 JDK + Android SDK 命令行工具）

```bash
gradle wrapper          # 生成 gradlew（仅需一次）
./gradlew assembleDebug     # 调试包
./gradlew assembleRelease   # 发布包（需配置签名）
```

## 配置签名（公开发布必填）

签名密钥是 App 的「身份证」：**丢失后无法再给已安装用户推更新，且绝不能提交到仓库或公开发送。** 请离线备份。

### 1. 生成密钥库（只需一次）

```bash
keytool -genkeypair -keystore abot-release.jks -storetype PKCS12 -alias abot \
  -keyalg RSA -keysize 2048 -validity 10950
```

### 2a. 云端编译：存入 GitHub Secrets

仓库 **Settings → Secrets and variables → Actions → New repository secret**，添加 4 个：

| Secret 名称 | 值 |
|---|---|
| `ABOT_KEYSTORE_BASE64` | 密钥库文件的 Base64：`base64 -w0 abot-release.jks` |
| `ABOT_KEYSTORE_PASSWORD` | 密钥库密码 |
| `ABOT_KEY_ALIAS` | 别名（如 `abot`） |
| `ABOT_KEY_PASSWORD` | 密钥密码 |

### 2b. 本机编译：`app/keystore.properties`（已在 .gitignore 中）

```properties
storeFile=../abot-release.jks
storePassword=密钥库密码
keyAlias=abot
keyPassword=密钥密码
```

`app/build.gradle.kts` 会自动读取以上两种配置之一，产出 `app/build/outputs/apk/release/app-release.apk`。

### 3. 查看证书指纹（公布给用户核对用）

```bash
keytool -list -v -keystore abot-release.jks | grep SHA256
```

## 更新记录

| 版本 | 变化 |
|---|---|
| v0.2.7 | 下拉刷新只在站点「首页」Tab 开放；报告/播客/关于等其他页面下滑不再触发刷新 |
| v0.2.6 | 修复部分桌面图标显示为全黑：自适应图标前景/背景由矢量渐变改为位图 |
| v0.2.5 | 更换 App 图标为「AB / ot_ 蓝棱镜胶囊」：银白字样 + 电光蓝胶囊 + 翡翠绿光标，含自适应、Android 7 传统、Android 13 主题图标三套 |
| v0.2.4 | 启动页改为直达 `app.abot.cc` 应用页（原先打开的是 abot.cc 官网首页）；Deep Link 同时支持 `app.abot.cc` 链接 |
| v0.2.3 | 下拉刷新改为只重拉数据，不整页重载；面板滚动中、播客播放中不触发；触发距离加到 88dp；Release 额外附带 `ABot-latest.apk`，官网下载页固定直链指向最新版 |

## 上架注意

- **Google Play**：上传 `.aab`（`./gradlew bundleRelease`）
- **国内应用商店**：需提供软件著作权、隐私政策、备案信息，且 App 内需提供账号注销入口与隐私政策弹窗（首次启动时提示）

## 常见定制

| 需求 | 修改位置 |
|---|---|
| 更换首页地址 | `MainActivity.kt` → `HOME_URL` |
| 修改 App 名称 | `res/values/strings.xml` → `app_name` |
| 修改包名 | `app/build.gradle.kts` → `applicationId`，并同步目录结构 |
| 修改主题色 | `res/values/colors.xml` → `abot_primary` |
| 修改图标 | 编辑 `tools/abot_icon.svg`，运行 `python3 tools/make_app_icon.py` 重新生成全部图标资源 |
| 版本号 | `app/build.gradle.kts` → `versionCode` / `versionName` |
