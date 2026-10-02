#!/usr/bin/env python3
"""用真实 MySQL 的 information_schema 校验 Java 实体注解。

这是最强的一层校验：不依赖文本解析 SQL，直接问数据库"这张表到底有哪些列"。

连接方式（环境变量，均有默认值，便于本地与 CI 复用）：
    DB_HOST      默认 127.0.0.1
    DB_PORT      默认 3306
    DB_USER      默认 root
    DB_PASSWORD  默认 root

两种运行模式：
    --mode=client  本地已装 mysql 客户端时直接调用（默认）
    --mode=docker  通过 `docker exec <容器> mysql` 执行（本地无客户端、但有容器时用）
    --container    配合 --mode=docker 指定容器名，默认 tj-schema-check

连不上数据库时以退出码 0 结束并打印 SKIP，避免在无数据库的环境里误报失败。
"""
import argparse
import os
import re
import shutil
import subprocess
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


def build_runner(args):
    host = os.getenv("DB_HOST", "127.0.0.1")
    port = os.getenv("DB_PORT", "3306")
    user = os.getenv("DB_USER", "root")
    password = os.getenv("DB_PASSWORD", "root")

    if args.mode == "docker":
        # 注意：mysql 客户端不带 -h 时会走本地 socket，所以必须显式给主机
        target = args.docker_host or host

        def run(sql):
            p = subprocess.run(
                ["docker", "exec", args.container, "mysql",
                 "-h", target, "-P", str(port), f"-u{user}", f"-p{password}",
                 "-N", "-B", "-e", sql],
                capture_output=True, text=True, encoding="utf-8", errors="replace")
            if p.returncode != 0:
                raise RuntimeError(p.stderr[:400])
            return p.stdout
        return run, f"docker exec {args.container} mysql -h {target}:{port}"

    if shutil.which("mysql") is None:
        return None, "未找到 mysql 客户端"

    def run(sql):
        p = subprocess.run(
            ["mysql", "-h", host, "-P", str(port), f"-u{user}", f"-p{password}",
             "-N", "-B", "-e", sql],
            capture_output=True, text=True, encoding="utf-8", errors="replace")
        if p.returncode != 0:
            raise RuntimeError(p.stderr[:400])
        return p.stdout
    return run, f"mysql {host}:{port}"


def camel_to_snake(name):
    s1 = re.sub(r"(.)([A-Z][a-z]+)", r"\1_\2", name)
    return re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", s1).lower()


def parse_entity(path):
    text = open(path, encoding="utf-8").read()
    tn = re.search(r"@TableName\(\s*(?:value\s*=\s*)?[\"`]?([A-Za-z0-9_]+)[\"`]?\s*\)", text)
    if not tn:
        return None
    lines = text.splitlines()
    cols = []
    for i, line in enumerate(lines):
        s = line.strip()
        if re.match(r"@TableField\s*\(\s*exist\s*=\s*false", s):
            continue
        fm = re.match(r'@TableField\(\s*(?:value\s*=\s*)?[`"\']([A-Za-z0-9_]+)[`"\']', s)
        if fm:
            cols.append((fm.group(1), i + 1))
            continue
        if re.match(r"@TableField\s*$", s) or (re.match(r"@TableField\s*\(", s) and not re.search(r"[`\"']", s)):
            for j in range(i + 1, min(i + 4, len(lines))):
                dm = re.match(r"\s*private\s+[\w<>,\[\]\. ]+\s+([A-Za-z0-9_]+)\s*;", lines[j])
                if dm:
                    cols.append((camel_to_snake(dm.group(1)), i + 1))
                    break
            continue
        if re.match(r"@TableField\s*\(", s):
            continue
        if re.match(r"@TableId\s*\(", s):
            for j in range(i + 1, min(i + 4, len(lines))):
                dm = re.match(r"\s*private\s+[\w<>,\[\]\. ]+\s+([A-Za-z0-9_]+)\s*;", lines[j])
                if dm:
                    gm = re.search(r'[\"`]([A-Za-z0-9_]+)[\"`]', s)
                    cols.append((gm.group(1) if gm else camel_to_snake(dm.group(1)), i + 1))
                    break
            continue
        dm = re.match(r"private\s+(?!static)([\w<>,\[\]\. ]+)\s+([A-Za-z0-9_]+)\s*;", s)
        if dm and not s.startswith("//"):
            prev = lines[i - 1].strip() if i > 0 else ""
            if re.match(r"@TableField\s*\(\s*exist\s*=\s*false", prev):
                continue
            cols.append((camel_to_snake(dm.group(2)), i + 1))
    return {"table": tn.group(1), "cols": cols, "path": path}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--mode", choices=["client", "docker"], default="client")
    ap.add_argument("--container", default="tj-schema-check",
                    help="--mode=docker 时，装有 mysql 客户端的容器名")
    ap.add_argument("--docker-host", default=None,
                    help="--mode=docker 时数据库主机名（默认取 DB_HOST）")
    args = ap.parse_args()

    run, how = build_runner(args)
    if run is None:
        print(f"SKIP: {how}，跳过真实数据库校验。")
        return 0

    try:
        run("SELECT 1;")
    except Exception as e:
        print(f"SKIP: 无法连接数据库（{how}）：{str(e)[:200]}")
        return 0

    out = run(
        "SELECT table_schema, table_name, column_name FROM information_schema.columns "
        "WHERE table_schema LIKE 'tj\\_%' ORDER BY table_schema, table_name, ordinal_position;")
    real = {}
    total_cols = 0
    for line in out.splitlines():
        if not line.strip():
            continue
        parts = line.split("\t")
        if len(parts) < 3:
            continue
        db, tbl, col = parts[0], parts[1], parts[2]
        real.setdefault(tbl, {}).setdefault(db, set()).add(col)
        total_cols += 1

    print(f"数据源：{how}")
    print(f"实际数据库：{len(real)} 张表、{total_cols} 个列（information_schema）")

    problems, checked = [], 0
    for mod in MODULES:
        base = os.path.join(ROOT, mod)
        if not os.path.isdir(base):
            continue
        for dp, _, fs in os.walk(base):
            if "target" in dp.split(os.sep):
                continue
            for fn in fs:
                if not fn.endswith(".java"):
                    continue
                p = os.path.join(dp, fn)
                ent = parse_entity(p)
                if not ent:
                    continue
                checked += 1
                rel = os.path.relpath(p, ROOT)
                t = ent["table"]
                if t not in real:
                    problems.append(f"[表不存在] {rel} → \"{t}\"")
                    continue
                dbs = real[t]
                if len(dbs) > 1:
                    problems.append(f"[表重名] {rel} → \"{t}\" 出现在 {list(dbs)}")
                union = set()
                for cs in dbs.values():
                    union |= cs
                miss = [(c, ln) for c, ln in ent["cols"] if c not in union]
                if miss:
                    problems.append(f"[列不存在] {rel} → \"{t}\" 缺: "
                                    + ", ".join(f"{c}(行{ln})" for c, ln in miss))

    print(f"校验实体：{checked} 个")
    print(f"问题数：{len(problems)}")
    for pb in problems:
        print("  " + pb)
    if problems:
        return 1
    print("结论：所有实体注解均与真实数据库结构一致。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
