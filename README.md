# goodybox-mobile

GoodyBox 待办云端同步 · 移动端（荣耀 Android）。

[![License](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

- **技术栈**：Kotlin + Jetpack Compose；Room（本地库）/ OkHttp+Retrofit（钉自建 CA）/ WorkManager（同步调度）/ DataStore / Glance（小组件，M5）；minSdk 26 / compileSdk 35
- **功能范围（一期 M3，2026-12-12 用户裁定收窄）**：月历视图（农历/节气/节日，观感延续桌面日历，日历只在 App 内显示）、待办增删改查、到点提醒（本地精确闹钟）、离线 outbox 同步（协议 v1.3）、**一个桌面小组件**（Glance 待办列表：今日/全部、显示/隐藏已完成可切换，直接勾选完成并同步）；荣耀推送兜底（M4）不在 M3
- **状态**：M3 开发中（2026-12-11 立项动工；需求单见 [requirements/20261211-m3-mobile-app.md](requirements/20261211-m3-mobile-app.md)）
- **需求真源**：桌面仓 [../desktop/requirements/20261209-todo-cloud-sync-prd.md](../desktop/requirements/20261209-todo-cloud-sync-prd.md) §7（移动端）、§8（数据契约）
- **同步协议真源**：服务端仓 `../server/docs/protocol.md` v1.3
- **分支口径**：master

## 本机构建（E 机）

- Android SDK 在 `D:\Android\Sdk`（AVD/Gradle 缓存也全在 D 盘：`D:\Android\avd`、`D:\Gradle`、`D:\GradleHome`）；`local.properties` 已指 `sdk.dir`
- 命令行构建（Git Bash）：

  ```bash
  cd F:/GoodyBox/mobile
  JAVA_HOME='D:\JAVA\jdk21' GRADLE_USER_HOME='D:\GradleHome' \
    /d/Gradle/gradle-8.9/bin/gradle.bat :app:assembleDebug --console=plain
  ```

  Gradle 依赖下载走代理：`D:\GradleHome\gradle.properties` 已配 systemProp 代理（127.0.0.1:17890）
- 单测：`gradle.bat :app:testDebugUnitTest`（含同步引擎协议语义单测 + 农历对拍单测）
- 联调：模拟器内访问宿主机服务端用 `http://10.0.2.2:18080`（登录页默认值）；对拍脚本 `../temp_scripts/script_mobile_sync_peer.py`
- 荣耀真机：APK 直装（`app/build/outputs/apk/debug/`），登录页服务器地址改内网/服务器地址

## License

本项目采用 [GNU General Public License v3.0（GPL-3.0）](LICENSE)授权：任何二次开发、分发的衍生作品都必须以 GPL-3.0 开源，闭源商用不被允许。
