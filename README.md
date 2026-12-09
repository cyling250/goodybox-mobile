# goodybox-mobile

GoodyBox 待办云端同步 · 移动端（荣耀 Android）。

- **技术栈**：Kotlin + Jetpack Compose；Room（本地库）/ OkHttp+Retrofit（钉自建 CA）/ WorkManager（同步调度）/ DataStore / Glance（小组件）；minSdk 26+
- **功能范围（一期）**：月历视图（农历/节气/节日，观感延续桌面日历）、待办增删改查、到点提醒（本地精确闹钟为主 + 荣耀推送兜底）、当日待办桌面小组件、离线 outbox 同步
- **状态**：M0 未开工（需求已定稿，见下方需求书）
- **需求真源**：桌面仓 [../desktop/requirements/20261209-todo-cloud-sync-prd.md](../desktop/requirements/20261209-todo-cloud-sync-prd.md) §7（移动端）、§8（数据契约）
- **同步协议真源**：服务端仓 `../server/docs/protocol.md`（M0 产出）
- **分支口径**：master；首次提交前仓库为空属正常
