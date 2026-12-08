"""随机刻冻结的 A/B 验证：不等待作物自然生长，直接推进真实入口 ServerLevel.tickChunk。

三个阶段：
1. A 区块（受保护）与 B 区块（对照）各种一份调试农田（CropBlock/StemBlock 优先，其余可增长方块随后），
   对两个区块各强制 200 回合 × 1000 次随机刻尝试；A 必须一个方块都不变，B 必须发生变化。
2. 反向验证：移除 A 的区域后继续强制推进，同一片农田必须发生变化——证明阶段 1 的零变化来自冻结生效，
   而不是农田本身没有可增长的作物。
3. 清理区域与 gamerule。

说明：这里调用的 ServerLevel.tickChunk 就是服务器区块刻循环里的同一个方法（也是 Lithium 注入的位置），
因此阶段 1 同时验证了拦截点和注入生效。
"""
import re

from rcon_client import execute

FROZEN = (4, 4)
CONTROL = (6, 4)
Y = 64
ROUNDS = 200
SPEED = 1000

CHANGED = re.compile(r"changed=(\d+)/(\d+)")
PLANTED = re.compile(r"种下 (\d+) 种方块")


def report(chunk):
    reply = execute([f"cpor debug report {chunk[0]} {chunk[1]}"])[0][1]
    print(reply)
    return int(CHANGED.search(reply).group(1)), reply


def farm(chunk):
    reply = execute([f"cpor debug farm {chunk[0]} {chunk[1]} {Y}"])[0][1]
    print(reply)
    return int(PLANTED.search(reply).group(1))


def main():
    failed = []
    try:
        execute([
            f"cpor add random rect {FROZEN[0]} {FROZEN[1]} {FROZEN[0]} {FROZEN[1]}",
            "gamerule doDaylightCycle false",
            "gamerule doWeatherCycle false",
            "gamerule randomTickSpeed 3",
            "time set noon",
            "weather clear",
        ])
        planted_frozen = farm(FROZEN)
        planted_control = farm(CONTROL)
        if planted_frozen < 4:
            failed.append("调试农田没有种下足够的作物")
        if planted_frozen != planted_control:
            failed.append("两个区块种下的方块数量不一致")

        execute([
            f"cpor debug ticks {FROZEN[0]} {FROZEN[1]} {ROUNDS} {SPEED}",
            f"cpor debug ticks {CONTROL[0]} {CONTROL[1]} {ROUNDS} {SPEED}",
        ])
        frozen_changed, frozen_reply = report(FROZEN)
        control_changed, control_reply = report(CONTROL)
        if "random=true" not in frozen_reply:
            failed.append("冻结区块未报告 random=true")
        if "random=false" not in control_reply:
            failed.append("对照区块不应报告 random=true")
        if frozen_changed != 0:
            failed.append(f"强制随机刻后冻结区块仍有 {frozen_changed} 个方块被改写")
        if control_changed == 0:
            failed.append("对照区块没有变化，强制随机刻没有生效")

        execute([f"cpor remove random rect {FROZEN[0]} {FROZEN[1]} {FROZEN[0]} {FROZEN[1]}"])
        execute([f"cpor debug ticks {FROZEN[0]} {FROZEN[1]} {ROUNDS} {SPEED}"])
        after_changed, _ = report(FROZEN)
        if after_changed == 0:
            failed.append("移除区域后同一片农田仍无变化，冻结结论不可信")
    finally:
        execute([f"cpor remove random rect {FROZEN[0]} {FROZEN[1]} {FROZEN[0]} {FROZEN[1]}"])

    if failed:
        for reason in failed:
            print("FAIL:", reason)
        raise SystemExit(1)
    print("PASS: forced random ticks leave the protected chunk untouched, control and unfrozen rerun still grow")


if __name__ == "__main__":
    main()
