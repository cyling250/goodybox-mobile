package com.goodybox.mobile.data.repo

import java.security.SecureRandom

/**
 * 待办条目 uuid 的生成与派生映射（单一口径，供仓库与桌面小组件共用）。
 *
 * ## 碰撞域：32 位 → 64 位
 * 原实现取 4 字节随机数 → 8 位 hex，即只有 32 位碰撞域。云端 uuid 是**跨设备共享
 * 命名空间**（服务端 uuid 列为 VARCHAR(64)，多设备同库），生日悖论：两台设备累计
 * 约 9000 条时重号概率已在 1% 量级（n ≈ 1.25·√2^32）。重号条目在服务端
 * `OnConflictStrategy.REPLACE` 语义下会**静默覆盖**另一条待办——用户看到的是
 * 「另一台设备上的待办凭空消失/被改写」，且无任何报错。
 * 现改 8 字节 → 16 位 hex：碰撞域 32 位 → 64 位，同一 9000 条规模下重号概率降到
 * 10^-12 量级，实际可视为不会发生。
 *
 * ## 旧数据共存策略：不迁移
 * uuid 只是字符串标识，全链路按 String 透传（Room 主键、协议 §3 wire 字段、小组件
 * action 参数），没有任何长度/格式校验。因此旧 8 位 hex 保持原样即可：新旧两种
 * 长度共存于同一命名空间，只有新生成的走 16 位。无需迁移脚本，也不会产生
 * 「新旧 id 被判为两条」的问题——重号判定只看字符串是否相等。
 */
object TaskIds {

    /** 新 id 的随机字节数：8 字节 = 64 位碰撞域（原 4 字节 = 32 位） */
    private const val NEW_UUID_BYTES = 8

    /** SecureRandom 单例（线程安全复用），避免每次生成 id 都新建 */
    private val RANDOM = SecureRandom()

    /** FNV-1a 64 位参数（非 hex 历史 id 的确定性回退映射用） */
    private const val FNV_OFFSET_BASIS = 0xcbf29ce484222325UL
    private const val FNV_PRIME = 0x100000001b3UL

    /** 生成新条目 id：16 位小写 hex（64 位碰撞域） */
    fun newUuid(): String {
        val bytes = ByteArray(NEW_UUID_BYTES)
        RANDOM.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * uuid → 小组件 LazyColumn 的稳定 itemId。
     *
     * 原实现是 `uuid.hashCode().toLong()`：只有 32 位，既与旧的 32 位碰撞域同源，
     * 又可能恰好等于 [androidx.recyclerview.widget.RecyclerView.NO_ID]（-1，Glance
     * 列表内部沿用同一约定）——撞上时条目会被当成「无 id」复用出错行。
     *
     * 现按 hex **无符号**解析：16 位 hex = 64 位，与 [newUuid] 的碰撞域一一对应，
     * 同一个 uuid 恒定映射。注意不能用 [String.toLong]：16 位 hex 超过 Long.MAX
     * （如以 f 开头）会溢出抛异常，无符号解析才能吃满 64 位。
     * 旧 8 位 hex（≤ 2^32-1）同样无符号解析，映射同样恒定。
     * 非 hex 历史数据（早期手写/测试桩 id，如 "t1"）退化为 64 位 FNV-1a，仍是确定性映射。
     */
    fun widgetItemId(uuid: String): Long {
        val parsed = uuid.hexToLongOrNull() ?: fnv1a64(uuid)
        // NO_ID(-1) 留给「无 id」语义；仅当 uuid 恰为 64 个 1 位时命中（2^-64），兜底挪开
        return if (parsed == -1L) 0L else parsed
    }

    /** 无符号 hex 解析（1~16 位）；含非 hex 字符或超长 → null */
    private fun String.hexToLongOrNull(): Long? {
        if (isEmpty() || length > 16) return null
        return runCatching { java.lang.Long.parseUnsignedLong(this, 16) }.getOrNull()
    }

    /** FNV-1a 64 位（确定性、无随机种子；仅用于非 hex 的历史 id） */
    private fun fnv1a64(value: String): Long {
        var hash = FNV_OFFSET_BASIS.toLong()
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            hash = hash xor byte.toLong()
            hash *= FNV_PRIME.toLong()
        }
        return hash
    }
}
