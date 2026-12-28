# GoodyBox Mobile —— R8（proguard-android-optimize.txt 全模式）keep 规则
#
# 目标：release 开混淆 + 资源收缩后，反射面（Retrofit 动态代理、kotlinx.serialization
# 运行时 serializer 查找、Room 生成的 *_Impl 反射实例化、Glance 组件由系统实例化、
# WorkManager 按类名反射构造 Worker）仍然可用。
#
# 说明：下列依赖已自带 consumer 规则，会由 AGP 自动合并（本轮逐包核对过）：
#   - retrofit2.pro         → 保活带 @retrofit2.http 注解的接口、签名属性、Continuation
#   - kotlinx-serialization-common.pro → 保活 @Serializable 类的 Companion.serializer()
#   - room-runtime proguard.txt        → -keep class * extends androidx.room.RoomDatabase
#   - work-runtime proguard.txt        → 保活 ListenableWorker 子类名与构造器
#   - glance-appwidget proguard.txt    → 保活 GeneratedMessageLite 字段与 ActionCallback 子类
#   - okhttp3.pro           → -dontwarn 平台相关类
# 下面仍显式写出对应规则：一是写明「为什么需要」的来龙去脉，二是防上游规则在升级中
# 变动/被裁，三是对 consumer 规则未覆盖的部分补齐。

# ---------- 通用属性 ----------
# Retrofit 反射泛型参数（Response<AuthResponse> 等）；InnerClasses/EnclosingMethod 是
# Signature 属性的依赖。R8 全模式会剥离未被 keep 的类的泛型签名。
-keepattributes Signature,InnerClasses,EnclosingMethod
# kotlinx.serialization 运行时读 @Serializable/@SerialName 注解；Retrofit 读方法注解。
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
# 崩溃栈可读性：保留行号；源码文件名统一重命名，避免泄漏目录结构
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-dontwarn javax.annotation.**

# ---------- kotlinx.serialization ----------
# 运行时 serializer 查找路径：Json.decodeFromString(serializer(KType), ...) 会按
# 「Companion 字段 / INSTANCE / $$serializer」反射定位序列化器。上游 consumer 规则已保活
# 这些入口，这里再保住我们自己的 DTO：Retrofit 转换器只能通过 body 的 KType 间接触达
# 这些类，R8 看不到直接引用，全模式下会把它们裁掉/内联掉。
-keep class com.goodybox.mobile.data.remote.** { *; }
# 生成的 $$serializer 内的 descriptor 字段（kotlinx.serialization ≥1.7 官方规则）：
# 关掉优化以避免 ProGuard 优化后字节码校验失败。
-keepclassmembers public class **$$serializer {
    private ** descriptor;
}

# ---------- Retrofit ----------
# ApiService 由 Proxy 动态生成实现类，R8 全模式看不到实现 → 必须显式保活（可混淆）。
-keep,allowobfuscation interface com.goodybox.mobile.data.remote.ApiService { *; }
# 泛型签名在 R8 全模式下对未保活的类直接剥离，suspend 函数的返回类型会丢
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# ---------- Room ----------
# RoomDatabase 用 Class.forName("<Database>_Impl") 反射实例化生成的实现类；
# 上游规则按「继承 RoomDatabase」传递覆盖到 AppDatabase_Impl，这里显式点名以防规则变动，
# 并保留无参构造（实例化入口）。
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.goodybox.mobile.data.db.AppDatabase_Impl { *; }
# @Entity 类只被生成的代码访问；保留整个实体（字段/构造器/伴生）以承受 schema 演进时的
# 列名与字段反射校验，代价仅数十字节。
-keep class com.goodybox.mobile.data.db.*Entity { *; }
# @Dao 接口由 KSP 生成实现类，接口方法名参与 SQL 绑定（生成代码直接调用，不受混淆影响），
# 但保留注解以便 Room 的 schema 校验与日志排查
-keepattributes *Annotation*

# ---------- Glance（桌面小组件） ----------
# GlanceAppWidgetReceiver 由系统按 manifest 名称实例化（AGP 会 keep manifest 组件，
# 但 AppWidget 本体是 receiver 内部 new 出来的，且 Glance 用反射读取 receiver 的
# glanceAppWidget 属性），故整体保活两个基类的子类。
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
# 小组件 action 参数（uuid 等）以 String 键经 protobuf 在 provider 进程内传递，
# 键名是运行期契约，混淆后会读不到参数（勾选失效）。
-keep class androidx.glance.action.ActionParameters { *; }

# ---------- WorkManager ----------
# SyncWorker 以类名入队（PeriodicWorkRequestBuilder<SyncWorker> 只是编译期便利），
# 运行时由 WorkerFactory 反射 getDeclaredConstructor(Context, WorkerParameters) 构造。
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-keepnames class * extends androidx.work.ListenableWorker

# ---------- Compose ----------
# Compose 运行时不做反射，仅需保住 @Composable 生成的 lambda 所属的 *Kt 类名不被 R8
# 合成到无关位置（Compose 编译器插入的 Composer 调用依赖稳定的类结构）。
# 默认的 proguard-android-optimize 已足够，此处不再额外 keep，避免无谓的体积膨胀。
