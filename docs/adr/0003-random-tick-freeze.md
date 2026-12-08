# ADR-0003: 随机刻冻结作为独立模式，并按区块回合入口拦截

## 日期
2026-12-08

## 状态
accepted

## 背景
Mechanomania 存档需要让指定区块的农作物与农田彻底静止：`freeze-updates` 只挡邻居通知与形状重算，
作物靠 random tick 生长、农田靠 random tick 改变湿度，两者都不在该契约内。

同时必须解决两个问题：

1. **范围**：不能只拦 `CropBlock.randomTick`。原版就有甘蔗/竹/仙人掌/下界疣/可可豆/海带/藤蔓/菌类等
   非 `CropBlock` 的可增长方块，模组还各自添加作物与农田；按方块 id 或类白名单枚举必然漏。
2. **验证成本**：等作物自然生长需要数千 tick，且受光照、湿度、昼夜影响；没有快速可判定的注入验证手段。

## 决策
新增第三模式 `freeze-random-ticks`，与现有两种模式正交：

- Mixin 注入 `ServerLevel.tickChunk(LevelChunk, int)` 的 `HEAD`，命中区域即 `ci.cancel()`。
  该方法是服务器区块刻循环里随机刻回合的唯一入口（Lithium 只在其内部 `@Redirect` 随机刻调用，
  不覆盖方法本身，HEAD 取消仍然生效）。
- 判定单位是区块，不是方块类型：一次 O(1) 空间桶查询，命中的区块整回合跳过，
  因此原版与 mod 作物、农田、植被、冰雪、火焰统一停止，不需要登记。
- 该回合同时承载雷击与降水（积雪/结冰），一并停止；这是“静止区域”的预期语义。
- 共享现有 `Snapshot` 与 `IndexBudget`，配置仍为 version 1，`mode` 枚举新增
  `freeze-random-ticks`；命令别名为 `random`，`/cpor status` 同时报告 `random=`。
- 调试探针（权限等级 2，显式命令才分配）：
  - `debug farm <chunkX> <chunkZ> <y>`：按注册表扫描 `CropBlock`/`StemBlock` 与非 `BushBlock` 可增长方块，
    在间隔一格的农田格上依次种植并记录初始状态；
  - `debug ticks <chunkX> <chunkZ> <rounds> [speed]`：直接调用真实入口 `ServerLevel.tickChunk`；
  - `debug report <chunkX> <chunkZ>`：输出 `random=` 与 `changed=N/M`。
- `tools/random_tick_regression.py` 做 A/B：受保护区块必须 `changed=0`，对照区块必须 `changed>0`，
  移除区域后同一片农田必须再次变化，防止“农田本来就不会长”造成的假阴性。

## 后果
- 正面：作物更新抑制覆盖全部原版与 mod 作物；热路径每个 tick 一次哈希查询；注入可在一秒内判定；
  调试记录上限 8 区块 × 64 格，重启清空，不进入正常 tick 循环。
- 代价 / 边界：
  - 随机刻是整区块粒度，区域内无法只让部分作物生长；需要选择性生长时不要启用。
  - scheduled tick（流体、红石、观察者）、block entity tick、实体交互（踩踏、骨粉、机器收获）不受控，
    与模式 B 一样仍需单独设计。
  - 依赖 `tickChunk` 方法签名（1.21.1 为 `tickChunk(LevelChunk, int)`）；升级 MC 版本必须重新验证。

## 备选方案（关键）
- **逐方块拦截 `BlockState.randomTick`**：每 tick 按随机刻次数做区块查询，开销更高；
  且必须按方块类判断，漏掉非 `BushBlock` 的增长方块与未来模组新增作物 → 放弃。
- **只拦 `CropBlock.randomTick`**：最省事，但农田湿度、甘蔗、菌类、藤蔓仍在变，语义不完整 → 放弃。
- **拦截所有 `setBlock` 写入**：能真正锁死状态，但 Create 机器、流体、区块加载都会持续写方块，
  会把机器卡死或引发不可预测的静默失败 → 放弃。
- **靠 gamerule `randomTickSpeed 0` 全局暂停**：影响整张地图且需要玩家反复切 gamerule → 放弃。
