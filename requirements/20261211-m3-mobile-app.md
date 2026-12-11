# 📋 需求单：goodybox-mobile M3（移动端 App 一期主体）

- **日期**：2026-12-11 ｜ **智能体**：Agent_20261211202500
- **一句话目标**：荣耀 Android App（Kotlin + Compose）实现用户登录、月历/日详情增删改查、到点提醒（本地精确闹钟）、与云端协议 v1.3 双向同步。
- **场景**：项目开发（PRD 已定稿的接续执行，非新需求探索）
- **交付物**：可直装 APK（自签 debug 起步，验收出 release 签名包）+ `mobile/` 仓全部源码 + 模拟器全流程验收记录
- **关键约束**：需求真源 = 桌面仓 `desktop/requirements/20261209-todo-cloud-sync-prd.md` §7/§8；协议真源 = `server/docs/protocol.md` **v1.3**；minSdk 26 / compileSdk 35；包名 `com.goodybox.mobile`（用户 12-11 选定）；显示名 GoodyBox；**不含**小组件（M5）与荣耀推送兜底（M4，且 v1.3 已移除推送注册端点）
- **验收标准**：android-emulator 全流程通过——登录/注册 → 月历浏览 → 待办增删改查 → 与 curl 模拟第二客户端双向同步对拍 → 到点提醒通知弹出；之后荣耀真机直装复验
- **AI代决假设**（随时可推翻）：
  1. 提醒通道 = AlarmManager `setExactAndAllowWhileIdle` 精确闹钟（App 通知，响铃+横幅），**不是**写入系统时钟 App——荣耀不向第三方开放时钟写入，PRD §7.3 已如此定稿；
  2. 联调后端 = 本机 18080（现存 H2 实例，邀请码 goodybox）；模拟器内经 `http://10.0.2.2:18080` 明文（协议允许本地联调明文），真机/生产切自建 CA 钉扎；
  3. 工具链：Gradle 8.9 + AGP 8.7.x + Kotlin 2.0.x + Compose BOM 稳定版；`android_create_app` 生成骨架后手写改造；
  4. SDK/AVD/Gradle 及其缓存全落 D 盘（用户 12-11 指令）：`D:\Android\Sdk`、`D:\Android\avd`、`D:\Gradle`、`D:\GradleHome`；
  5. 登录三件事范围即 PRD M3 全量（月历含农历/节气/节日移植），小组件与推送不在本轮。

## 变更记录

### 2026-12-12 11:35 · 用户指令：显/隐完成连点失效修复 + 移除桌面日历组件
1. **显/隐完成连点失效根修**：原实现把"目标值"放 RemoteViews extras，第二次点击若刷新滞后会点到陈旧 PendingIntent 把值设回去——改为**无参纯翻转**（Action 每次读当前值取反，陈旧 extras 无法吞点击）。日志双翻转实证（true→false→true）。
2. **移除桌面日历组件**（用户裁定：日历回归 App 内，只做精待办组件）：删 CalendarWidget/Receiver/provider xml/manifest 声明，WidgetsUpdater 仅刷待办组件。已放置的日历组件实例会在组件列表中失效，长按移除即可（一次性）。
3. pill 视觉修正：未选中态从灰字（像禁用钮）改为墨字透底，两态都保持"可按"观感。

### 2026-12-12 11:20 · 用户指令：显示不全修复 + 待办卡片双切换 + 组件增删自由
1. **日历显示不全修复**：2 格高渲染溢出——`SizeMode.Responsive` 细化三档（<170dp 本周紧凑条[无农历]；170~250dp 整月紧凑[无农历]；≥250dp 整月完整[含农历]），紧凑格=日期印 18dp+圆点行。已实证：周条渲染无裁切。
2. **待办卡片双切换**：卡片头部【今日/全部】【显完成/隐完成】四 pill（选中朱砂底），偏好落 DataStore（todo_scope/todo_show_done），`ToggleScopeAction`/`ToggleShowDoneAction` 即改即刷。实证：「全部」切出桌面端全部真实待办（日期前缀+滚动）、「今日」切回默认。
3. **组件增删自由 + App 图标**：组件增删归用户（launcher 长按删除/列表添加）；GoodyBox App 图标在应用抽屉（朱砂），拖到桌面即成快捷图标，删组件不影响 App。
- 注意：已放置旧实例**保留旧跨度**，需删除重放才按新默认（满行 5 列×2 格）；Glance `LocalSize` 报响应档位近似值，旧实例档位可能错配，重放即正。模拟器手势自动化（删除/拖拽/resize）多次被系统手势劫持，组件重放交用户手动。

### 2026-12-12 11:00 · 用户指令三连：尺寸标准 / 勾选反馈 / 两端自动同步
1. **尺寸标准**：两卡片宽恒满一行（targetCellWidth=满宽，仅纵向拉伸），高默认/最低 2 格、最多 4 格（maxResizeHeight=300dp）。日历组件 `SizeMode.Responsive`：2 格=本周条紧凑视图、3~4 格=整月网格；待办列表随高度自然增减。
2. **勾选反馈**（日志还原：22:41 用户点击勾选框把已完成的 remi0002 toggle 回未完成——toggle 语义+完成态视觉弱所致）：完成条目标题加「✓ 」前缀绿字；全链路日志落位（`goodybox-widget`/`goodybox-repo`/`goodybox-sync` 三个 tag，勾选/变更/对账全程可查）。
3. **两端自动同步**：App 端机制实证（peer 22:50:25 推送 → 长轮询唤醒，App 22:50 即完成对账，月历圆点即时 +1）；桌面端机制同源（T-136），GoodyBox.exe 在线但**最后活跃约 2h 前**——桌面同步开关/状态需用户在桌面设置页瞄一眼。**账号统一**：模拟器已切换 xiaopenggu（桌面同账号），月历与桌面数据完全互见；真机装 APK 后务必用 xiaopenggu 登录。

### 2026-12-11 23:30 · 用户指令：配色与桌面端主题一致
- 真源对齐：`desktop/src/core/calendar/CalendarTheme.cpp` 四方向亮暗 token **逐字**搬入 `ui/theme/GoodyPalette.kt`（paper 宣纸墨朱/pine 松烟青瓷/gilt 黛夜鎏金/dusk 暮山紫；未知 id 回退 paper 同桌面语义）。
- 应用面：App 内 MaterialTheme 由 token 生成（朱砂做 primary/今日印、节气绿做 tertiary、超时红做 error）；月历加**周末列朱砂染**（表头+日期字，桌面惯例）；日详情三态色随方向。
- 小组件两枚全部 token 化（明暗随系统），底板=panelSolid、今日=朱砂印、圆点=三态色；launch 图标底色改朱砂 #B0432C。
- 设置页新增「外观·配色方向」四向可切，切换即刷 App 主题与两小组件；偏好存 DataStore `calendar_theme`（默认 paper，与桌面 ini 默认一致）。
- 验收（模拟器）：App 月历与两小组件纸墨装截图核对全对（mobile_44~47）。

### 2026-12-11 22:30 · 用户指令：桌面小组件提前并扩为两个（原 M5 只有一个）
用户裁定"日历必须是桌面日历形态"，原 M5 的"当日待办小组件"提前到 M3 并扩为**两个小组件**（Jetpack Glance 实现）：
1. **GoodyBox 日历（4×4）**：月历网格 + 农历/节气/节日小字（与 App 内同算法同配色），有待办日期下圆点（灰=等待/绿=完成，最多 3 点），今日高亮；点格进 App 日详情；标题行点进 App。
2. **GoodyBox 待办（4×2 起，可纵拉）**：今日待办一条一条列表（时间 + 标题 + 勾选框，超时红字桌面同口径），桌面直接勾完成（ToggleDoneAction 走 TaskRepository 出口→防抖同步）；点条目进日详情。
- 刷新链路：本地改动/同步落库/进程启动/开机广播四处主动刷新 + 系统 updatePeriodMillis 半小时兜底（跨天自愈）。
- 验收记录（模拟器，2026-12-11 22:2x）：两组件上桌渲染全对（圆点/红字/农历全对齐 App 口径）；桌面勾选 remi0002 → 8 秒内服务端 `done:true, cursor 6` 全通。
