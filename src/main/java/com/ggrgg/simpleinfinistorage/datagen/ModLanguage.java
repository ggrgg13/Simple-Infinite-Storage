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
        addBlock(ModBlocks.IO_BLOCK, zh ? "存储输入输出端口" : "Storage I/O Port");
        addBlock(ModBlocks.EXTENDER_BLOCK, zh ? "存储扩展方块" : "Storage Extender");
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
        add("terminal.sort.name", zh ? "按名称" : "Name");
        add("terminal.sort.amount", zh ? "按数量" : "Amount");
        add("terminal.sort.item_id", zh ? "按物品 ID" : "Item ID");
        add("terminal.sort.name.tooltip", zh ? "按名称排序，再次点击切换升序/降序" : "Sort by name; click again to reverse");
        add("terminal.sort.amount.tooltip", zh ? "按数量排序，再次点击切换升序/降序" : "Sort by amount; click again to reverse");
        add("terminal.sort.item_id.tooltip", zh ? "按物品 ID 排序，再次点击切换升序/降序" : "Sort by item ID; click again to reverse");
        add("terminal.page.previous", zh ? "上一页" : "Previous page");
        add("terminal.page.next", zh ? "下一页" : "Next page");
        add("terminal.crafting", zh ? "合成台" : "Crafting");
        add("terminal.craftable", zh ? "可合成 %s 次" : "Craftable: %s");
        add("terminal.page", zh ? "第 %s/%s 页" : "Page %s/%s");
        add("terminal.inventory", zh ? "背包" : "Inventory");
        add("terminal.batch_progress", zh ? "批量合成：已完成 %s，剩余 %s" : "Crafting: %s done, %s left");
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
        add("terminal.grid_full", zh ? "合成格已满，请先清空一格" : "Crafting grid is full; clear a cell first");
        add("terminal.batch_running", zh ? "已有批量合成进行中" : "A crafting batch is already running");
        add("craft.status.empty", zh ? "把存储中的物品放入合成格" : "Add stored items to the ghost grid");
        add("craft.status.ok", zh ? "配方有效" : "Recipe available");
        add("craft.status.no_recipe", zh ? "没有匹配的配方" : "No matching recipe");
        add("craft.status.catalyst_not_supported", zh ? "该配方需要真实催化剂留在格中，无法幽灵合成" : "This recipe needs a real catalyst in the grid and cannot be ghost-crafted");
        add("craft.status.loading", zh ? "正在检查材料…" : "Checking ingredients…");
        add("craft.status.unavailable", zh ? "存储不可用" : "Storage unavailable");
        add("craft.status.unresolvable", zh ? "存在无法解析的物品种类" : "A type cannot currently be resolved");
        add("craft.status.error", zh ? "配方解析出错" : "Recipe evaluation failed");
        add("craft.status.insufficient", zh ? "材料不足" : "Not enough ingredients");
        add("craft.insufficient", zh ? "材料不足或产物数量已到上限" : "Not enough ingredients or output limit reached");
        add("craft.progress.started", zh ? "开始批量合成" : "Crafting batch started");
        add("craft.progress.running", zh ? "批量合成中" : "Crafting batch running");
        add("craft.progress.done", zh ? "批量合成完成" : "Crafting batch finished");
        add("craft.progress.cancelled", zh ? "批量合成已取消" : "Crafting batch cancelled");
        add("craft.progress.ghost_changed", zh ? "合成格已改变，批量已取消" : "Grid changed; batch cancelled");
        add("craft.progress.inventory_full", zh ? "背包已满，批量合成停止" : "Inventory full; batch stopped");
        add("craft.progress.insufficient", zh ? "材料不足，批量合成停止" : "Insufficient ingredients; batch stopped");
        add("craft.progress.amount_overflow", zh ? "产物数量溢出，批量合成停止" : "Output amount would overflow; batch stopped");
        add("craft.progress.overflow", zh ? "数量溢出，批量合成停止" : "Amount overflow; batch stopped");
        add("craft.progress.storage_busy", zh ? "存储暂时不可用，批量合成停止" : "Storage became unavailable; batch stopped");
        add("craft.progress.error", zh ? "合成失败，批量合成停止" : "Crafting failed; batch stopped");
        add("craft.progress.no_change", zh ? "合成完成" : "Craft finished");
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
        add("screen.simple_infinite_storage.io_settings", zh ? "存储端口设置" : "Storage Port Settings");
        add("io.input", zh ? "输入：%s" : "Input: %s");
        add("io.output", zh ? "输出：%s" : "Output: %s");
        add("io.on", zh ? "开" : "On");
        add("io.off", zh ? "关" : "Off");
        add("io.target", zh ? "目标：%s" : "Target: %s");
        add("io.face.north", zh ? "北" : "North");
        add("io.face.east", zh ? "东" : "East");
        add("io.face.south", zh ? "南" : "South");
        add("io.face.west", zh ? "西" : "West");
        add("io.face.up", zh ? "上" : "Up");
        add("io.face.down", zh ? "下" : "Down");
        add("io.input_speed", zh ? "输入速率" : "Input speed");
        add("io.output_speed", zh ? "输出速率" : "Output speed");
        add("io.selector", zh ? "输出选择器（JSON）" : "Output selector (JSON)");
        add("io.selector.hint", zh ? "留空表示无输出选择器；例如 {\"kind\":\"all\"}" : "Empty disables output; e.g. {\"kind\":\"all\"}");
        add("io.use_all", zh ? "填入“全部”" : "Use all");
        add("io.apply", zh ? "应用并保存" : "Apply and save");
        add("io.speed_hint", zh ? "速率单位为物品/刻；-1 表示仅受配置上限约束。" : "Speed is items/tick; -1 uses the config ceiling.");
        add("io.config_limits", zh ? "配置上限：输入 %s，输出 %s（-1 = 不限）" : "Config ceilings: input %s, output %s (-1 = unlimited)");
        add("io.notice.saved", zh ? "端口设置已保存到存档数据库。" : "Port settings saved to the save database.");
        add("io.notice.invalid", zh ? "端口设置无效或端口已不存在。" : "Port settings are invalid or the port no longer exists.");
        add("io.notice.invalid_number", zh ? "速率必须是 -1 或非负整数。" : "Speed must be -1 or a non-negative integer.");
        add("io.notice.invalid_selector", zh ? "选择器无效：%s" : "Invalid selector: %s");
    }
}
