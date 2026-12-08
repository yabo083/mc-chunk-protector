"""把空岛测试世界初始化成可用平台（幂等，可重复执行）。

世界本身由 dev-server/server.properties 的 flat + air 层生成；这里只补一块 17x17 平台、
固定白天与晴朗天气，保证随机刻测试不受昼夜和降水干扰。
"""
from rcon_client import execute

COMMANDS = [
    "gamerule doMobSpawning false",
    "gamerule doDaylightCycle false",
    "gamerule doWeatherCycle false",
    "gamerule randomTickSpeed 3",
    "time set noon",
    "weather clear",
    "fill -8 62 -8 8 62 8 stone",
    "fill -8 63 -8 8 63 8 grass_block",
    "setworldspawn 0 64 0",
]

for command, response in execute(COMMANDS):
    print(f"{command} => {response}")
print("PASS: void test world prepared")
