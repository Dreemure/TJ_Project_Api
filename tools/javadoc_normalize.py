#!/usr/bin/env python3
"""把"紧跟声明的 /* ... */"批量改写为 /** ... */（Javadoc）。

这是 check_javadoc.py 的修复侧工具，判定规则完全一致（只用强信号，不猜关键词）：
  - 单行内联块注释（如 /* 课程相关 */）    -> 不动
  - 与声明之间有空行的游离说明注释          -> 不动
  - 紧跟声明的块注释                       -> 改写为 /** ... */

用法：
    python tools/javadoc_normalize.py           # 干跑，只报告不改
    python tools/javadoc_normalize.py --apply   # 落盘
"""
import argparse
import os
import re
import sys

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

MODULES = ["tj-auth", "tj-common", "tj-course", "tj-data", "tj-exam",
           "tj-gateway", "tj-learning", "tj-media", "tj-microservice-sdk",
           "tj-message", "tj-pay", "tj-promotion", "tj-remark",
           "tj-search", "tj-trade", "tj-user"]

DECL = re.compile(
    r"^\s*(public|protected|private|static|final|abstract|synchronized|class|interface|enum|record|"
    r"@interface|void|int|long|short|byte|char|boolean|float|double|"
    r"[A-Za-z_][A-Za-z0-9_]*(\s*<[^>]*>)?(\s*\[\])?\s+[A-Za-z_][A-Za-z0-9_]*\s*[;=(\[])")


def iter_java():
    for mod in MODULES:
        base = os.path.join(ROOT, mod)
        if not os.path.isdir(base):
            continue
        for dp, _, fs in os.walk(base):
            if "target" in dp.split(os.sep) or ".git" in dp.split(os.sep):
                continue
            for fn in fs:
                if fn.endswith(".java"):
                    yield os.path.join(dp, fn)


def attached_to_declaration(lines, start):
    i, guard = start, 0
    while i < len(lines) and guard < 40:
        guard += 1
        t = lines[i].strip()
        if t == "":
            return False
        if t.startswith("@") or t.startswith("//"):
            i += 1
            continue
        if t.startswith("/*") or t.startswith("*"):
            return False
        return bool(DECL.match(t))
    return False


def normalize_file(path):
    """返回 (改写块数, 新内容行列表)；无改动时块数为 0。"""
    lines = open(path, encoding="utf-8").read().splitlines()
    changed = 0
    i = 0
    while i < len(lines):
        s = lines[i].strip()
        if re.match(r"^/\*(?![\*!])", s):
            if re.search(r"\*/\s*$", s) and s.index("*/") > s.index("/*") + 2:
                i += 1
                continue
            close = -1
            for j in range(i + 1, len(lines)):
                if re.search(r"\*/\s*$", lines[j]):
                    close = j
                    break
                if lines[j].strip().startswith("/*"):
                    break
            if close > i:
                if attached_to_declaration(lines, close + 1):
                    idx = lines[i].index("/*")
                    lines[i] = lines[i][:idx] + "/**" + lines[i][idx + 2:]
                    changed += 1
                i = close + 1
                continue
        i += 1
    return changed, lines


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true", help="落盘修改（默认只干跑）")
    args = ap.parse_args()

    total_blocks, total_files, details = 0, 0, []
    for path in iter_java():
        changed, lines = normalize_file(path)
        if changed:
            total_blocks += changed
            total_files += 1
            details.append(f"  {os.path.relpath(path, ROOT)}  ({changed} 处)")
            if args.apply:
                with open(path, "w", encoding="utf-8", newline="\n") as f:
                    f.write("\n".join(lines) + "\n")

    for d in details:
        print(d)
    print(f"可改写块数 = {total_blocks}，涉及文件 = {total_files}")
    print("已写入磁盘。" if args.apply else "干跑模式（加 --apply 才落盘）。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
