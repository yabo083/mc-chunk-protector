# 本地验证与部署

## 构建

```text
./gradlew build
# Windows cmd: gradlew.bat build
```

使用 Java 21；Gradle Wrapper 固定为 8.14.3。`build` 已包含索引和区域编辑器回归。将 `build\libs\mcchunkprotector-1.1.0.jar` 放入 MC 1.21.1 / NeoForge 21.1.219 服务端的 `mods\`。不需要 KubeJS、Rhino、GUI 或客户端安装。

配置默认位于 `<world>/serverconfig/mcchunkprotector/regions.json`，每个存档独立。文件不存在时可直接用 `/cpor add ...` 创建；也可复制 `config-schema/regions.example.json`。

## OP 命令

```text
/cpor status [<chunkX> <chunkZ>]
/cpor add <place|freeze|random> here
/cpor add <place|freeze|random> rect <x1> <z1> <x2> <z2>
/cpor remove <place|freeze|random> here
/cpor remove <place|freeze|random> rect <x1> <z1> <x2> <z2>
/cpor reload
/cpor debug farm here [<y>]
/cpor debug farm <chunkX> <chunkZ> <y>
/cpor debug ticks here <rounds> [speed]
/cpor debug ticks <chunkX> <chunkZ> <rounds> [speed]
/cpor debug report here
/cpor debug report <chunkX> <chunkZ>
```

`here` 使用执行者当前位置的区块；矩形参数是区块坐标且包含两端。每条命令只操作执行者所在维度。所有命令要求权限等级 2。

## 运行语义

- 命令保存后立即发布新快照；外部文件变更最多约 40 ticks 后加载。
- 模式 B 接受初始状态，只阻止之后的邻居通知和形状重算写入冻结目标。
- 模式 C 在区块回合入口取消随机刻：作物/农田/植被/冰雪静止，mod 作物自动覆盖。
- `debug ticks` 用真实入口 `ServerLevel.tickChunk` 强制推进随机刻，不需要等作物自然生长；`debug report` 输出 `random=` 与 `changed=N/M`。
- 卸载 mod 后不再拦截。已保存到世界中的异常 `BlockState` 仍会保留，直到后续原版更新改变它。
- `dev-server` 使用空岛超平坦 `world-void`。实际世界回归需启动服务器并启用 RCON，然后运行：
  - `python tools\setup_void_world.py`（出生点平台与天气，幂等）
  - `python tools\cpor_regression.py`
  - `python tools\freeze_regression.py`
  - `python tools\random_tick_regression.py`
