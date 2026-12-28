# 优化台账（goodybox-mobile）

> 由 /optimize 流水线维护。基线 commit：`7da1ab9`（2026-12-14）。
> 本次范围：mobile 批次（三应用优化运行之一；desktop/server 批次见各自仓 docs/optimization/ledger.md）。

## 基线

- 测试：10 用例，其中 SyncEngineTest 9/9 因 `android.util.Log not mocked` **存量红**（见 handover P-001）→ 优化后 **55/55 全绿**（修复存量＋新增 45）
- 测试设施：JUnit4 + 手写 Fake（`Fakes.kt`）+ kotlinx-coroutines-test 虚拟时钟；无 Robolectric / androidTest（远期项）
- 覆盖率工具：未接（kover/jacoco 未配置——下轮测试域候选）

## 批次

| 批 | 内容 | 状态 |
|---|---|---|
| M1 | 崩溃链封堵：登录地址校验（trim＋http/https 前缀＋toHttpUrlOrNull，不合格不落盘不重建不发请求）；`createApi` 包 runCatching＋失败回退占位 api＋`engine.reportError` 引导（启动崩溃循环闭环）；CA 导入预校验；UI 出口（save/toggleDone/delete/requestSyncNow/wipeLocalData）runCatching 收口进 lastError；reconcile 兜底 catch（CancellationException 重抛）；manifest 权限去重；.gitignore 补 *.log（用户裁定） | ✅ |
| M2 | 存量红修复（isReturnDefaultValues）＋补测试 45：ApiModels 10 / NetworkCall 9 / TriggerOf 7（private→internal）/ LoginValidator 11（校验抽纯函数）/ SyncEngineWaitLoop 2（虚拟时钟退避＋pushPending 防死循环）/ LunarBoundary 6；取消语义加固 5 处（onFailure 首行重抛 CancellationException） | ✅ 红绿自证过 |
| M3 | 行为修复：`allowBackup=false`（凭据防备份外泄）；错过提醒聚合补发（trigger 已过＋未通知＋未完成，发送成功才落 notified）；FAB 直达新增页；登录三字段 rememberSaveable；`rememberNow()` 每分钟 tick（跨午夜高亮/超时红自愈）；is24HourFormat 跟系统；切主题不再全量重排闹钟；明文 HTTP 警示（host∉联调白名单）；LunarParityTest ClassLoader 警告消除 | ✅ |
| M4 | UI/DRY：`TodoForm.kt` 表单单源收敛（编辑弹窗/新增页壳化，等价对拍 11 项全过）；键盘遮挡三件套（verticalScroll＋imePadding＋consumeWindowInsets＋manifest adjustResize）；成功提示 Snackbar 化（复用 AppRoot host）；values-night 暗色冷启动不闪白；surfaceVariant 微差底色（lerp 6%，8 组同族）；月份单标题；翻月 animateContentSize（Motion.FAST） | ✅ |
| M5 | 清理：小组件兜底死逻辑（36 字符 UUID 启发式永不命中）；Daos 死方法 ×2（observeAll/countsBetween，Fakes 桩连带删）；ApiService 四端点加协议预留注记；SecureRandom companion 单例；SDK_INT≥26 恒真分支；SyncEngine 构造转手；全限定名 import 化；README 版本行＋代码结构节＋单测现状 | ✅ |

**总结：5/5 批验收通过，零回滚、零返工。** 修改代理自报异常 1 起（M3 manifest"幻删"）经验收澄清为误读 diff（handover P-003）；desktop 仓 D5 验收对叠加 hunk 的归属误判由主审裁定纠正（详 desktop 台账）。

## 主审过滤 / 待用户

- [缓/待用户] nsc 明文白名单收紧（domain-config 仅放行 10.0.2.2 等联调地址，其余禁明文）——主审代决为仅加登录页明文警示，白名单留用户裁决
- [缓] 暗色 textSecondary 对比度处于 AA 边缘（约 4.5:1）——提亮一档属视觉决策待用户
- [缓] DayScreen 待办行容器卡片化（与设置页 16dp 卡风格统一）——视觉口味待用户
- [登记不动] `fallbackToDestructiveMigration()`（v1 无碍；首次 schema 升版前必须改正规 Migration，否则离线 pending 丢失）；提醒 requestCode/通知 id 用 `uuid.hashCode()` 的极小碰撞面（个人量级可忽略）
- [观察] 已完成条目被重新打开会重置 notified → 下次重算补发一条汇总提醒（语义成立；若嫌噪音可加时间窗衰减）
- [既定裁决] Motion 360/550ms 为 T-146 Apple 体系既定值，超出通用 300ms 基准属有意设计，勿改
- [真机目验清单] 坏地址登录不崩且有提示→重启自愈进登录页；坏 CA 导入提示不落盘；改系统时间跨提醒时刻重启→收到错过汇总；FAB 直达新增；登录页转屏输入不丢；跨午夜今日高亮/超时红翻转；新增页键盘弹起可达底部字段；导入 CA/存设备名 Snackbar 可见；暗色杀进程重启不闪白

## 覆盖率进度

- 用例数：10（9 红）→ **55/55**；新增覆盖面：协议 JSON 解析四开关、Network.call 全分支、闹钟决策 6 分支、登录校验矩阵、waitLoop 退避与防死循环、农历压缩表四边
- 工具化：未接覆盖率工具（下轮 `/optimize 测试` 候选：kover 接入＋androidTest 起步）

## 下次续接入口

- `/optimize 测试`：androidTest 起步（DAO 用 Room in-memory、WidgetActionActivity 参数解析）；SyncEngine waitLoop 更多分支；kover 覆盖率基线
- 功能域候选（本轮登记未施工）：提醒补发时间窗衰减；小组件兜底参数键变动后的行为核对
- 用户侧：真机目验清单见上；协议 §8 边界（服务端侧）与桌面 401 弹窗联动已在 T-147 闭环
