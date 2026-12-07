#!/usr/bin/env python3
"""失败诊断。

GitHub 每步只保留约 10 条注解，重要信息必须挤进第 1 条：
第 1 条 = 总览（失败任务名 / 各模块测试统计+失败名单 / class 文件查找 / 日志尾），
之后每条 = 一个失败用例明细（最多 8 条）。
用法: test-failures.py [gradle输出日志]
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

MAX_DETAIL = 8


def load_log() -> str:
    path = sys.argv[1] if len(sys.argv) > 1 else "gradle-output.log"
    try:
        with open(path, errors="replace") as f:
            return f.read()
    except Exception:
        return ""


def collect_xml():
    """按结果目录汇总: 目录 -> [tests, failures+errors, [失败用例名...]]"""
    dirs = {}
    details = []
    for path in sorted(glob.glob("**/build/test-results/**/TEST-*.xml", recursive=True)):
        try:
            root = ET.parse(path).getroot()
        except Exception:
            continue
        d = os.path.dirname(path)
        t = int(root.get("tests") or 0)
        f = int(root.get("failures") or 0)
        e = int(root.get("errors") or 0)
        acc = dirs.setdefault(d, [0, 0, []])
        acc[0] += t
        acc[1] += f + e
        for case in root.iter("testcase"):
            bad = case.find("failure")
            if bad is None:
                bad = case.find("error")
            if bad is None:
                continue
            name = f"{case.get('classname', '').split('.')[-1]}#{case.get('name', '')}"
            acc[2].append(name)
            msg = (bad.get("message") or "").strip().replace("\n", " ")[:200]
            trace = (bad.text or "").strip().splitlines()
            head = " | ".join(line.strip() for line in trace[:4])[:400]
            tail = " | ".join(line.strip() for line in trace[-6:])[:500]
            variant = path.split("build/test-results/")[-1].split("/")[0]
            details.append(f"[{variant}] {name} — {msg} ‖ {head} ‖ 尾:{tail}")
    return dirs, details


def find_classes():
    needles = ["DynamicUserActionManager.class", "FullscreenImageViewerKt.class"]
    bases = [
        "app/tv/build/classes",
        "app/tv/build/classes/kotlin",
        "app/tv/build/tmp/kotlin-classes",
    ]
    hits = []
    for base in bases:
        if not os.path.isdir(base):
            continue
        for root, _dirs, files in os.walk(base):
            for n in needles:
                if n in files:
                    hits.append(os.path.join(root, n))
    return hits


def main() -> int:
    log = load_log()
    dirs, details = collect_xml()

    parts = []

    tasks = re.findall(r"Execution failed for task '([^']+)'", log)
    if tasks:
        parts.append("失败任务: " + ", ".join(tasks))

    # 编译错误单独成条：沙箱取不到 Actions 日志（blob 域名不通），注解是唯一通道。
    # Kotlin 的 e: 行和 javac 的 error: 行都在日志尾部附近，取最后 8 条就够定位。
    compile_errs = [
        line.strip()
        for line in log.splitlines()
        if line.startswith("e: ") or re.search(r"\berror: ", line)
    ]
    if compile_errs:
        parts.append(
            "编译错误: " + " ⏎ ".join(line[:300] for line in compile_errs[-8:])
        )

    for d in sorted(dirs):
        t, bad, names = dirs[d]
        if bad == 0:
            continue
        short = d.replace("build/test-results/", "")
        name_str = ", ".join(names[:4]) + ("…" if len(names) > 4 else "")
        parts.append(f"{short}: {t}测{bad}败 [{name_str}]")

    hits = find_classes()
    if hits:
        parts.append("class找到: " + "; ".join(hits[:4]))
    else:
        where = "app/tv/build存在:" + ",".join(sorted(os.listdir("app/tv/build"))[:10]) \
            if os.path.isdir("app/tv/build") else "app/tv/build不存在"
        parts.append("class三处(classes/kotlin/tmp)都没找到 " + where)

    tail_lines = [line for line in log.splitlines() if line.strip()][-2:]
    if tail_lines:
        parts.append("日志尾: " + " ⏎ ".join(line.strip()[:160] for line in tail_lines))

    if not parts:
        parts.append("gradle 日志与测试 XML 都没拿到失败信息（可能编译阶段就挂了）")

    overview = " ‖ ".join(parts).replace("%", "%25").replace("\n", " ")
    print(f"::error title=失败总览::{overview[:3500]}")

    for detail in details[:MAX_DETAIL]:
        print(f"::error title=测试失败::{detail.replace('%', '%25')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
