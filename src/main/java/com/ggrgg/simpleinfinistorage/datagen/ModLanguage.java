package com.ggrgg.simpleinfinistorage.datagen;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;

import net.minecraft.data.PackOutput;
import net.neoforged.neoforge.common.data.LanguageProvider;

public final class ModLanguage extends LanguageProvider {
    private final String locale;

    public ModLanguage(PackOutput output, String locale) {
        super(output, SimpleInfiniteStorage.MODID, locale);
        this.locale = locale;
    }

    @Override
    protected void addTranslations() {
        boolean zh = "zh_cn".equals(locale);
        addBlock(ModBlocks.STORAGE_BLOCK, zh ? "无限存储方块" : "Infinite Storage Block");
        addBlock(ModBlocks.IO_BLOCK, zh ? "无限存储输入输出端口" : "Infinite Storage IO Port");
        addBlock(ModBlocks.EXTENDER_BLOCK, zh ? "无限存储扩展方块" : "Infinite Storage Extender");
        add("itemGroup.simple_infinite_storage", zh ? "简单无限存储" : "Simple Infinite Storage");
        add("message.simple_infinite_storage.copy_disabled",
                zh ? "复制已关闭：该存储记录已有其他生效的方块。" : "Copying is disabled: this record already has another active block.");
        add("message.simple_infinite_storage.unavailable",
                zh ? "存储数据库当前不可用。" : "The storage database is currently unavailable.");
        add("message.simple_infinite_storage.invalid_binding",
                zh ? "该方块没有有效的存储绑定。" : "This block has no valid storage binding.");
        add("screen.simple_infinite_storage.terminal", zh ? "存储终端" : "Storage Terminal");
        add("terminal.search", zh ? "搜索物品…" : "Search items…");
        add("terminal.clear_grid", zh ? "清空合成格" : "Clear grid");
        add("terminal.sort.name.tooltip", zh ? "按名称排序" : "Sort by name");
        add("terminal.sort.amount.tooltip", zh ? "按数量排序" : "Sort by amount");
        add("terminal.sort.item_id.tooltip", zh ? "按物品 ID 排序" : "Sort by item ID");
        add("terminal.autofocus.tooltip", zh ? "打开时自动聚焦搜索栏：%s" : "Auto-focus search on open: %s");
        add("terminal.autorefill.tooltip", zh ? "合成自动补充（优先消耗存储）：%s" : "Crafting auto-refill (consume storage first): %s");
        add("terminal.state.loading", zh ? "正在载入存储…" : "Loading storage…");
        add("terminal.state.unavailable", zh ? "存储当前不可用" : "Storage is unavailable");
        add("terminal.state.missing", zh ? "该存储记录已被删除" : "This storage record was deleted");
        add("terminal.loading", zh ? "正在读取该物品种类，请稍候" : "Loading this type, please retry");
        add("terminal.not_ready", zh ? "存储尚未就绪" : "Storage is not ready");
        add("terminal.no_such_type", zh ? "该物品种类已不存在" : "That stored type no longer exists");
        add("terminal.opaque_type", zh ? "未知或无法解析的存储类型（数据已保留）" : "Unknown or unresolvable stored type (preserved)");
        add("terminal.inventory_full", zh ? "背包空间不足" : "Not enough inventory space");
        add("terminal.none_available", zh ? "没有可转移的物品" : "Nothing available to transfer");
        add("terminal.busy", zh ? "存储写入队列已满，请稍后再试" : "Storage write queue is busy, retry shortly");
        add("command.simple_infinite_storage.invalid_id",
                zh ? "无效的记录 ID：需要 32 位十六进制字符。" : "Invalid record id: expected 32 hexadecimal digits.");
        add("command.simple_infinite_storage.unavailable",
                zh ? "存储数据库当前不可用。" : "The storage database is currently unavailable.");
        add("command.simple_infinite_storage.read_failed",
                zh ? "读取存储元数据失败：%s" : "Reading storage metadata failed: %s");
        add("command.simple_infinite_storage.unknown_record",
                zh ? "不存在记录 %s；此命令不会创建记录。" : "Record %s does not exist; this command never creates records.");
        add("command.simple_infinite_storage.unknown_item",
                zh ? "未知物品 ID：%s" : "Unknown item id: %s");
        add("command.simple_infinite_storage.list.header",
                zh ? "存储记录 第 %s/%s 页（共 %s 条）" : "Storage records page %s/%s (%s total)");
        add("command.simple_infinite_storage.list.entry",
                zh ? "%s · %s 种 · 逻辑大小约 %s 字节 · 已知绑定 %s"
                        : "%s · %s types · logical size ~%s bytes · known bindings %s");
        add("command.simple_infinite_storage.list.empty", zh ? "没有存储记录。" : "No storage records exist.");
        add("command.simple_infinite_storage.inspect.summary",
                zh ? "记录 %s：%s 种物品，逻辑大小约 %s 字节，绑定 %s 个方块"
                        : "Record %s: %s types, logical size ~%s bytes, bound to %s blocks");
        add("command.simple_infinite_storage.inspect.amount", zh ? "物品 %s 的存储数量：%s" : "Stored amount of %s: %s");
        add("command.simple_infinite_storage.inspect.absent", zh ? "该记录中没有物品 %s（或没有匹配默认组件）。"
                : "Type %s is absent from this record (or its default components do not match).");
        add("command.simple_infinite_storage.give.done", zh ? "已给予 %s 一个绑定到 %s 的存储方块。"
                : "Gave %s a storage block bound to %s.");
        add("command.simple_infinite_storage.delete.need_confirm",
                zh ? "记录 %s 含有 %s 种物品；确认删除请追加 confirm。" : "Record %s holds %s types; append confirm to delete.");
        add("command.simple_infinite_storage.delete.bound",
                zh ? "该记录仍被 %s 个已知方块绑定；强制删除请追加 force（这些方块将失效）。"
                        : "Record is still bound to %s known blocks; append force to delete anyway (those blocks become invalid).");
        add("command.simple_infinite_storage.delete.force_warning",
                zh ? "警告：%s 个仍指向该记录的方块将变为失效，不会被重新绑定。" : "Warning: %s blocks still pointing to this record become invalid and are never rebound.");
        add("command.simple_infinite_storage.delete.done", zh ? "已删除记录 %s；文件收缩稍后由 SQLite 复用页面完成。"
                : "Deleted record %s; SQLite reclaims pages for reuse later.");
        add("command.simple_infinite_storage.delete.refused_busy",
                zh ? "写入队列暂满，删除未执行。" : "Write queue is busy; deletion was not performed.");
        add("message.simple_infinite_storage.structure_invalid",
                zh ? "扩展结构无效：需要恰好一个已加载的主存储方块。" : "Invalid extension structure: exactly one loaded main storage block is required.");
        add("screen.simple_infinite_storage.io_settings", zh ? "无限存储输入输出端口" : "Infinite Storage IO Port");
        add("io.on", zh ? "开" : "On");
        add("io.off", zh ? "关" : "Off");
        add("io.all_on", zh ? "全部开启" : "All on");
        add("io.all_off", zh ? "全部关闭" : "All off");
        add("io.face.north", zh ? "北" : "North");
        add("io.face.east", zh ? "东" : "East");
        add("io.face.south", zh ? "南" : "South");
        add("io.face.west", zh ? "西" : "West");
        add("io.face.up", zh ? "上" : "Up");
        add("io.face.down", zh ? "下" : "Down");
        add("io.face.short.north", zh ? "北" : "N");
        add("io.face.short.east", zh ? "东" : "E");
        add("io.face.short.south", zh ? "南" : "S");
        add("io.face.short.west", zh ? "西" : "W");
        add("io.face.short.up", zh ? "上" : "U");
        add("io.face.short.down", zh ? "下" : "D");
        add("io.face.enabled", zh ? "此面启用：%s" : "Face enabled: %s");
        add("io.face.input", zh ? "接受输入：%s" : "Accept input: %s");
        add("io.face.output", zh ? "启用输出：%s" : "Enable output: %s");
        add("io.face.tooltip", zh ? "%s · %s · 输入%s · 输出%s" : "%s · %s · input %s · output %s");
        add("io.row.nbt", zh ? "匹配 NBT：%s" : "Match NBT: %s");
        add("io.row.durability", zh ? "匹配耐久：%s" : "Durability: %s");
        add("io.row.whitelist", zh ? "白名单" : "Whitelist");
        add("io.row.blacklist", zh ? "黑名单" : "Blacklist");
        add("io.row.mode.tooltip", zh ? "筛选模式：%s" : "Filter mode: %s");
        add("io.search", zh ? "输出文本分类" : "Output text classification");
        add("io.search.hint", zh ? "#c:ingots !#c:copper | #c:gems" : "#c:ingots !#c:copper | #c:gems");
        add("io.search.legend.logic", zh ? "空格 = 且（同时满足）   | = 或（任一）   ! = 排除"
                : "space = AND   | = OR   ! = exclude");
        add("io.search.legend.terms", zh ? "# 标签   * 物品ID   @ 模组ID   $ 提示文本"
                : "# tag   * item ID   @ modID   $ tooltip");
        add("io.search.restriction", zh ? "输出文本仅接受 #标签、*物品ID、@模组ID；显示名和 $tooltip 只用于终端搜索。"
                : "Output text accepts only #tag, *item id and @modid; names and $tooltip are terminal-only.");
        add("io.apply", zh ? "应用并保存" : "Apply & Save");
        add("io.output.speed", zh ? "输出速度" : "Output speed");
        add("io.output.frequency", zh ? "输出频率" : "Frequency");
        add("io.output.speed.tooltip", zh
                ? "输出速度：每个输出面在每个输出 tick 最多输出的物品数量。\n-1 表示不限速；服务器配置上限和内部预算仍然生效。"
                : "Output speed: maximum items sent by each output face per output tick.\n-1 = unlimited; server config ceiling and internal budgets still apply.");
        add("io.output.frequency.tooltip", zh
                ? "输出频率：整个端口两次输出之间的间隔，单位为 tick。\n1 = 每 tick 输出；20 = 每秒输出一次。"
                : "Output frequency: ticks between whole-port output passes.\n1 = every tick; 20 = once per second.");
        add("io.redstone.heading", zh ? "红石" : "Redstone");
        add("io.redstone.value.on", zh ? "开" : "On");
        add("io.redstone.value.off", zh ? "关" : "Off");
        add("io.redstone.value.ignore", zh ? "无影响" : "No effect");
        add("io.redstone.tooltip.on", zh
                ? "红石模式：开\n有信号：强制启用所有面。\n无信号：整个端口关闭。\n输入 / 输出开关仍然生效。\n点击切换；点击保存按钮后生效。"
                : "Redstone mode: On\nSignal: all faces forced on.\nNo signal: entire port off.\nInput / output switches still apply.\nClick to cycle; Apply & Save to keep.");
        add("io.redstone.tooltip.off", zh
                ? "红石模式：关\n有信号：整个端口关闭。\n无信号：强制启用所有面。\n输入 / 输出开关仍然生效。\n点击切换；点击保存按钮后生效。"
                : "Redstone mode: Off\nSignal: entire port off.\nNo signal: all faces forced on.\nInput / output switches still apply.\nClick to cycle; Apply & Save to keep.");
        add("io.redstone.tooltip.ignore", zh
                ? "红石模式：无影响\n忽略红石信号。\n每个面按各自的“此面启用”设置运行。\n输入 / 输出开关仍然生效。\n点击切换；点击保存按钮后生效。"
                : "Redstone mode: No effect\nRedstone signals are ignored.\nFaces use their own Face enabled settings.\nInput / output switches still apply.\nClick to cycle; Apply & Save to keep.");
        add("io.notice.saved", zh ? "已保存全部六个面的设置。" : "Saved settings for all six faces.");
        add("io.notice.invalid", zh ? "设置无效或端口已不存在。" : "Settings invalid or port unavailable.");
        add("io.notice.invalid_selector", zh ? "输出分类无效：%s" : "Invalid output classification: %s");
        add("io.notice.invalid_number", zh ? "输出速度和输出频率必须是整数。" : "Output speed and output frequency must be whole numbers.");
        add("io.notice.speed_range", zh ? "输出速度必须为 -1 或不小于 0。" : "Output speed must be -1 or at least 0.");
        add("io.notice.frequency_range", zh ? "输出频率至少为 1 tick。" : "Output frequency must be at least 1 tick.");
    }
}
