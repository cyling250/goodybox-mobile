# 项目交接文档（goodybox-mobile）
> 本文档由 AI 维护，用于任务交接。主档 ≤ 500 行，旧条目见 docs/handover/archive/（暂无）。
> 最后更新：2026-12-14 19:5x · Agent_20261214120000

## 项目快照
- 维护智能体：Agent_20261214120000
- GoodyBox Android App：Kotlin 2.0 + Jetpack Compose（Material3）+ Room + DataStore + OkHttp/Retrofit + WorkManager + Glance；单 Activity + Compose Navigation（五路由），**无 ViewModel 层**——手写服务定位器 `Graph`（object 单例），UI 直调 `Graph.repo/engine` + Room Flow `collectAsState`；同步状态收敛 `SyncEngine.state`（StateFlow），401/登出走 `authEvents` SharedFlow 收口。
- 功能域：登录/注册（地址校验 http/https+可解析）、月历（农历/节气/节日，`GoodyPalette` 四方向×明暗八套逐字对齐桌面 `CalendarTheme.cpp`）、待办 CRUD（表单单源 `TodoForm.kt`）、AlarmManager 精确提醒（全量重排 `recomputeAll`＋错过聚合补发）、协议 v1.3 双向同步（镜像基线＋账号游标＋条目级 LWW，Mutex 串行对账）、待办小组件（Glance，显隐完成无参纯翻转）。
- 协议真源：`../server/docs/protocol.md` v1.3（含 §8 实现边界备忘）；需求真源：`../desktop/requirements/20261209-todo-cloud-sync-prd.md` §7/§8。
- 构建命令（Git Bash，照抄勿临场拼）：
  `JAVA_HOME="D:\JAVA\jdk21" PATH="/d/JAVA/jdk21/bin:$PATH" GRADLE_USER_HOME="D:\GradleHome" "D:/Gradle/gradle-8.10.2/bin/gradle" -p "E:/goodybox/mobile" :app:testDebugUnitTest :app:assembleDebug --console=plain`
  （SDK 在 `D:\Android\Sdk`，local.properties 已配 sdk.dir；本机 gradle 不在 PATH 用全路径；路径一律正斜杠——反斜杠被 MSYS 吃掉）
- 测试：**55 纯 JVM 用例全绿**（同步语义 9＋waitLoop 2、协议解析 19、闹钟决策 7、登录校验 11、农历对拍 1＋边界 6）；JUnit4＋手写 Fake（`Fakes.kt`）＋coroutines-test 虚拟时钟；`unitTests.isReturnDefaultValues=true`；androidTest 无（远期项）。
- 红线：凭据（token/deviceId/CA）只存本机 DataStore 且 `allowBackup=false`；不做小组件以外的推送；协议字段改动三端（desktop/mobile/server）同步；动效 token 集中 `Motion.kt`（T-146 Apple 体系 360/550ms 为既定裁决，勿"规范化"到 300ms）。

## 历史任务
- 维护智能体：Agent_20261214120000

### T-152 三应用优化（/optimize）mobile 批次：M1-M5 五批（原号 T-150，随桌面仓撞号重编——线上 T-150 已被定时三件套占用）
- 执行智能体：Agent_20261214120000
- 结果：✅ 五批全过零回滚——崩溃链封堵（坏 URL/坏 CA 双保险＋启动自愈占位回退）、单测 10（其中 9 存量红）→55 全绿、行为修复批（备份排除/错过补发/FAB 直达/跨午夜/制式）、表单 DRY 收敛＋UI 三态补齐、死代码清理；12-14 批完成后未提交，12-16 随三仓批次统一提交入库
- 相关坑：P-001~P-003 ｜ 台账：[docs/optimization/ledger.md](optimization/ledger.md)
> 更早任务：项目级编号沿用桌面仓 handover——T-145/146/147 对应本仓 commit dc7bb0d（小组件重设计/动效体系/同步时效），T-143 发版 c817a6a、开源准备 69781ea、公开化 7da1ab9；M3 一期 dfdd0d0；骨架 de9daac；M3 期间用户指令迭代史见 requirements/20261211-m3-mobile-app.md 变更记录（组件尺寸标准/勾选反馈/双切换/日历组件移除等）

## 当前任务
- 维护智能体：Agent_20261214120000

（无——占位）

## 踩坑记录
- 维护智能体：Agent_20261214120000

### P-001 存量单测 9/9 红：android.util.Log not mocked
- 关联任务：T-152 ｜ 记录智能体：Agent_20261214120000
- 现象：SyncEngineTest 全红 `RuntimeException: Method i in android.util.Log not mocked`——基线即红，非当批引入（git stash 复跑实证）。
- 原因：T-147 往 reconcile 里加 Log.i 时未配 JVM 单测豁免，android.jar 桩对 Log 一律抛错。
- 解决：build.gradle.kts `testOptions { unitTests { isReturnDefaultValues = true } }`。教训：往纯 JVM 可测路径引入 android.* 调用时同步配豁免。
### P-002 命令行环境三坑：gradle PATH / JDK 版本 / MSYS 路径
- 关联任务：T-152 ｜ 记录智能体：Agent_20261214120000
- 现象：`gradle` 不在 PATH；默认 JDK 8 跑不动 AGP 8.7；`-p "E:\goodybox\mobile"` 反斜杠被 Git Bash 吃掉报 Cannot convert URL。
- 原因：本机 Gradle 8.10.2 装在 `D:\Gradle\gradle-8.10.2` 未入 PATH；AGP 需 JDK 17+；MSYS 路径转换把 `\` 当转义。
- 解决：全路径＋正斜杠调用＋JAVA_HOME 切 jdk21＋GRADLE_USER_HOME=D:\GradleHome（见快照命令）。教训：构建命令照抄快照。
### P-003 跨批次叠 diff 的归属误判
- 关联任务：T-152 ｜ 记录智能体：Agent_20261214120000
- 现象：M3 修改代理报 manifest 权限"被并行删除"；另有一验收代理对叠加工作区的 hunk 做 mtime 归属取证误判前批改动为当批越界（desktop 仓 D5 验收误判不通过，主审裁定纠正）。
- 原因：多批次叠加未提交时 `git diff` 是对 HEAD 的全量含前批改动；后批编辑同文件会重写整文件 mtime，时间戳取证失准。
- 解决：按批验收以工单文件清单＋该批 diff 语义归属核对，跨批 hunk 先查前批验收记录再定性。教训：叠加批次流程中验收工单须写明对照基线含前批已验收改动。
> 冷坑索引：（暂无）

## 修改台账
- 维护智能体：Agent_20261214120000

- 2026-12-14 19:5x Agent_20261214120000 ｜ 全板块 ｜ 初建 ｜ mobile 仓 handover 初版（快照/T-152（原编 T-150 撞号重编）/坑 P-001~003/台账）＋ optimization/ledger.md 初建（M1-M5 运行记录）
- 2026-12-16 21:1x Agent_20261216201200 ｜ git(批次提交推送 d08c2e0 走代理) / 测试(gradle :app:testDebugUnitTest 55 绿，jdk21+D:\Gradle\gradle-8.10.2) / handover(T-150→T-152 撞号重编随桌面仓线、docs/ 首次入库) ｜ 用户令「本地和远程合并…推送，提交」：T-152 mobile 批次入库推送（12-14 批完成未提交，今日三仓统一收尾） ｜ gradle 不在 PATH 且 D:\Gradle 直下无 bin——实为 gradle-8.10.2\bin（P-002 再证）；desktop 仓无 gh CLI，release 走 REST+curl
