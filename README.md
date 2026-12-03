# ABot for Android

将 **https://abot.cc** 封装为原生安卓 App 的 WebView 壳工程。

## 功能特性

- WebView 加载 abot.cc，支持 JavaScript / localStorage / Cookie（第三方 Cookie 已放行）
- 系统返回键：网页内后退，退无可退才退出
- 下拉刷新（SwipeRefreshLayout）
- 文件下载：调用系统 DownloadManager，保存到「下载」目录
- 文件上传：支持 `<input type="file">`（相册 / 文件选择器）
- 站外链接自动用系统浏览器打开；`tel:` / `mailto:` 等交给系统
- 网络异常时展示友好的离线提示页
- 沉浸式状态栏 + 启动屏（品牌蓝底 Logo）
- 自适应图标（Android 8+）+ 各分辨率传统图标
- 支持 Deep Link：`https://abot.cc/...` 可从外部直接唤起 App
- JS Bridge：网页可通过 `window.ABot.getAppVersion()`、`window.ABot.openExternal(url)` 调用原生能力

## 本机环境要求（仅方式二 / 三需要）

- Android Studio（Hedgehog 或更新版本）
- JDK 17
- Android SDK 34

## 构建

### 方式一：GitHub Actions 云端编译（推荐，本机无需安装任何东西）

工程已内置 `.github/workflows/build-apk.yml`，步骤：

1. 注册 / 登录 [GitHub](https://github.com)，新建一个 **Private** 仓库（如 `abot-android`）
2. 把本目录所有文件（含 `.github` 隐藏目录）上传到仓库并提交到 `main` 分支
3. 打开仓库的 **Actions** 标签页，会自动运行「Build APK」工作流（约 3–8 分钟）
4. 运行结束后，在该次运行页面底部 **Artifacts** 点击 **ABot-debug** 下载 ZIP，解压得到 `app-debug.apk`
5. 把 APK 传到手机安装即可（需允许「安装未知来源应用」）

以后修改代码只需 push，APK 会自动重新编译。也可在 Actions 页点击 **Run workflow** 手动触发。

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

## 配置签名（发布到应用商店必填）

```bash
keytool -genkey -v -keystore abot.keystore -alias abot -keyalg RSA -keysize 2048 -validity 10000
```

然后在 `app/build.gradle.kts` 的 `android {}` 中加入：

```kotlin
signingConfigs {
    create("release") {
        storeFile = file("../abot.keystore")
        storePassword = "你的密码"
        keyAlias = "abot"
        keyPassword = "你的密码"
    }
}
buildTypes {
    release {
        signingConfig = signingConfigs.getByName("release")
        ...
    }
}
```

> 请勿将 keystore 与密码提交到公开仓库。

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
| 修改图标 | `res/drawable/ic_launcher_foreground.xml` 及各 `mipmap-*` |
| 版本号 | `app/build.gradle.kts` → `versionCode` / `versionName` |
