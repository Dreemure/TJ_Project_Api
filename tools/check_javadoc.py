#!/usr/bin/env python3
"""Javadoc 规范检查：紧跟声明的文档块必须用 /** ... */，不能用 /* ... */。

判定规则（只用强信号，避免误伤实现注释）：
  1. 单行内联块注释（如 /* 课程相关 */）        -> 允许，它是分组标签
  2. 与声明之间有空行（游离的说明性注释）        -> 允许，作者有意写成独立注释
  3. 紧跟声明（跳过注解与行注释后即遇声明）      -> 违规，本意就是 Javadoc

规则 3 的语义是"这个注释是在描述它下面那个声明"，所以必须是 Javadoc 才会被 IDE 与
javadoc 工具识别。
"""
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
    """从 start 行起（跳过注解 / 行注释）是否紧接着一个声明。空行 => 不附着。"""
    i = start
    guard = 0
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


def main():
    problems = []
    scanned = 0
    for path in iter_java():
        scanned += 1
        rel = os.path.relpath(path, ROOT)
        lines = open(path, encoding="utf-8").read().splitlines()
        i = 0
        while i < len(lines):
            s = lines[i].strip()
            if re.match(r"^/\*(?![\*!])", s):
                # 1. 单行内联块注释：允许
                if re.search(r"\*/\s*$", s) and s.index("*/") > s.index("/*") + 2:
                    i += 1
                    continue
                # 收集块
                close = -1
                for j in range(i + 1, len(lines)):
                    if re.search(r"\*/\s*$", lines[j]):
                        close = j
                        break
                    if lines[j].strip().startswith("/*"):
                        break
                if close > i:
                    if attached_to_declaration(lines, close + 1):
                        problems.append(f"{rel}:{i+1}: 紧跟声明的文档块应使用 /** 而非 /*")
                    i = close + 1
                    continue
            i += 1

    print(f"扫描 Java 文件：{scanned} 个")
    print(f"违规文档块：{len(problems)} 处")
    for p in problems:
        print("  " + p)
    if problems:
        print("\n修复：把这些块开头的 /* 改为 /**（tools/javadoc_normalize.py 可批量处理）。")
        return 1
    print("Javadoc 规范检查通过。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
