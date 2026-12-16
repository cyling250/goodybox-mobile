# goodybox-mobile

GoodyBox 待办云同步 · Android 移动端。

[![License](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

- **技术栈**：Kotlin + Jetpack Compose；Room（本地库）/ OkHttp+Retrofit（钉自建 CA）/ WorkManager（同步调度）/ DataStore / Glance（桌面小组件）；minSdk 26 / compileSdk 35
- **功能范围**：月历视图（农历/节气/节日，观感延续桌面日历，日历只在 App 内显示）、待办增删改查、到点提醒（本地精确闹钟）、离线 outbox 同步（协议 v1.3）、**一个桌面小组件**（Glance 待办列表：今日/全部、显示/隐藏已完成可切换，直接勾选完成并同步）
- **同步协议**：[goodybox-sync-server · docs/protocol.md](https://github.com/cyling250/goodybox-sync-server/blob/master/docs/protocol.md)（v1.3：移除推送 token 注册端点；v1.2：401 文案契约统一；v1.1：/sync/wait + 首同步以服务端为准）
- **姊妹仓库**：[桌面端](https://github.com/cyling250/goodybox) ｜ [服务端](https://github.com/cyling250/goodybox-sync-server)
- **当前版本**：v0.8.0 · 协议 v1.3

## 代码结构

- `ui/`：Compose 界面层（登录、月历、日详情、新增待办、设置、主题动效）
- `data/`：数据层——Room 本地库、DataStore 偏好、Retrofit 远端接口与同步引擎/仓库门面
- `lunar/`：农历/节气等历法换算（纯 Kotlin）
- `remind/`：到点提醒——精确闹钟的触发时间决策与重排
- `sync/`：同步调度外壳——前台常驻服务 + WorkManager 周期兜底
- `widget/`：Glance 桌面小组件——待办列表卡片与勾选跳板

单测现状：同步语义、协议解析、闹钟决策、农历对拍、登录校验等均为纯 JVM 单测，运行命令见下方构建节。

## 构建

需 JDK 17+ 与 Android SDK（`local.properties` 指定 `sdk.dir`）。仓库未带 Gradle Wrapper：用 Android Studio 直接打开，或用本机 Gradle（8.9+）命令行：

```bash
gradle :app:assembleDebug --console=plain    # 调试 APK → app/build/outputs/apk/debug/
gradle :app:testDebugUnitTest                # 单测（含同步引擎协议语义 + 农历对拍）
```

- 模拟器联调：模拟器内访问宿主机服务端用 `http://10.0.2.2:<端口>`（登录页可改服务器地址）
- 真机：APK 直装，登录页填自建服务端地址

## License

本项目采用 [GNU General Public License v3.0（GPL-3.0）](LICENSE)授权：任何二次开发、分发的衍生作品都必须以 GPL-3.0 开源，闭源商用不被允许。
