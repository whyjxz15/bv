#!/usr/bin/env python3
"""扫描 Gradle 测试结果 XML，把失败的用例写成 GitHub Actions ::error 注解。"""
import glob
import sys
import xml.etree.ElementTree as ET


def main() -> int:
    paths = sorted(glob.glob("**/build/test-results/**/TEST-*.xml", recursive=True))
    shown = 0
    for path in paths:
        if shown >= 40:
            break
        try:
            root = ET.parse(path).getroot()
        except Exception:
            continue
        for case in root.iter("testcase"):
            if shown >= 40:
                break
            bad = case.find("failure")
            if bad is None:
                bad = case.find("error")
            if bad is None:
                continue
            name = f"{case.get('classname', '')}#{case.get('name', '')}"
            msg = (bad.get("message") or "").strip().replace("\n", " ")[:200]
            trace = (bad.text or "").strip().splitlines()
            head = " | ".join(line.strip() for line in trace[:4])[:400]
            tail = " | ".join(line.strip() for line in trace[-6:])[:500]
            # 从路径里带出变体名（.../build/test-results/testDebugUnitTest/TEST-*.xml）
            variant = path.split("build/test-results/")[-1].split("/")[0]
            out = f"[{variant}] {name} — {msg} ‖ {head} ‖ 尾:{tail}".replace("%", "%25")
            print(f"::error title=测试失败::{out}")
            shown += 1
    if shown == 0:
        print("::error title=测试失败::测试结果 XML 里没有失败用例（可能编译阶段就挂了）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
