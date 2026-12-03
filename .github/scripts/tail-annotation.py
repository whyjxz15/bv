#!/usr/bin/env python3
"""把日志的头尾写成 GitHub Actions ::error 注解（注解可经 REST API 读取）。

用法: tail-annotation.py <logfile> <title>
"""
import sys
import pathlib


def ann(title: str, chunk: list[str]) -> None:
    msg = "\n".join(chunk).replace("%", "%25").replace("\r", "").replace("\n", "%0A")
    print(f"::error title={title}::{msg}")


def main() -> int:
    path = sys.argv[1]
    title = sys.argv[2] if len(sys.argv) > 2 else "log"
    try:
        lines = pathlib.Path(path).read_text(errors="replace").splitlines()
    except Exception:
        lines = []
    if not lines:
        print(f"::error title={title}::日志为空或不存在: {path}")
        return 0
    ann(f"{title} — 输出开头", lines[:20])
    ann(f"{title} — 输出结尾", lines[-60:])
    return 0


if __name__ == "__main__":
    sys.exit(main())
