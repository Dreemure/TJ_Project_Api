"""校验 MyBatis-Plus 实体注解与 db/schema.sql 的真实表/列是否一致。"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCHEMA = os.path.join(ROOT, "db", "schema.sql")

MODULES = ["tj-auth", "tj-common", "tj-course", "tj-data", "tj-exam",
           "tj-gateway", "tj-learning", "tj-media", "tj-microservice-sdk"]


def load_schema(path):
    """返回 {(db, table): {column: sqltype}}"""
    raw = open(path, "rb").read()
    for enc in ("utf-8", "gbk", "gb18030"):
        try:
            text = raw.decode(enc)
            break
        except UnicodeDecodeError:
            continue
    else:
        raise RuntimeError("无法解码 schema.sql")

    tables = {}
    current_db = None
    current_table = None
    # CREATE TABLE `x` ( ... ) ENGINE=...
    token = re.compile(r"USE\s+`([^`]+)`|CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?`([^`]+)`\s*\((.*?)\n\)\s*ENGINE",
                       re.IGNORECASE | re.DOTALL)
    for m in token.finditer(text):
        if m.group(1):
            current_db = m.group(1)
            continue
        current_table = m.group(2)
        body = m.group(3)
        cols = {}
        for line in body.splitlines():
            line = line.strip()
            cm = re.match(r"^`([^`]+)`\s+([a-zA-Z]+)", line)
            if cm:
                cols[cm.group(1)] = cm.group(2).lower()
        tables[(current_db, current_table)] = cols
    return tables


def camel_to_snake(name):
    s1 = re.sub(r"(.)([A-Z][a-z]+)", r"\1_\2", name)
    return re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", s1).lower()


def parse_entity(path):
    """提取 @TableName 与字段 → 列名映射"""
    text = open(path, encoding="utf-8").read()
    tn = re.search(r"@TableName\(\s*(?:value\s*=\s*)?[\"`]?([A-Za-z0-9_]+)[\"`]?\s*\)", text)
    if not tn:
        return None
    table = tn.group(1)
    cols = []
    # @TableField("`key`") / @TableField(value="x") / @TableField(exist=false)
    lines = text.splitlines()
    for i, line in enumerate(lines):
        s = line.strip()
        # 非持久化字段必须先跳过（exist = false）
        if re.match(r"@TableField\s*\(\s*exist\s*=\s*false", s):
            continue
        fm = re.match(r'@TableField\(\s*(?:value\s*=\s*)?[`"\']([A-Za-z0-9_]+)[`"\']', s)
        if fm:
            cols.append((fm.group(1), i + 1))
            continue
        # 有 @TableField 但无显式列名（裸注解或无列名参数）→ 用字段名推导
        if re.match(r"@TableField\s*$", s) or (
                re.match(r"@TableField\s*\(", s) and not re.search(r"[`\"']", s)):
            # 往下找字段声明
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
        # 无注解的 private 字段（靠驼峰自动映射），但要排除 @TableField(exist=false) 后的那一行
        dm = re.match(r"private\s+(?!static)([\w<>,\[\]\. ]+)\s+([A-Za-z0-9_]+)\s*;", s)
        if dm and not s.startswith("//"):
            prev = lines[i - 1].strip() if i > 0 else ""
            if re.match(r"@TableField\s*\(\s*exist\s*=\s*false", prev):
                continue
            cols.append((camel_to_snake(dm.group(2)), i + 1))
    return {"table": table, "cols": cols, "path": path}


def main():
    tables = load_schema(SCHEMA)
    by_table = {}
    for (db, t), cols in tables.items():
        by_table.setdefault(t, []).append((db, cols))

    print("=" * 70)
    print(f"schema.sql 解析结果：{len(tables)} 张表")
    print("=" * 70)

    problems = []
    entity_count = 0
    for mod in MODULES:
        base = os.path.join(ROOT, mod)
        if not os.path.isdir(base):
            continue
        for dirpath, _, files in os.walk(base):
            if "target" in dirpath.split(os.sep):
                continue
            for fn in files:
                if not fn.endswith(".java"):
                    continue
                p = os.path.join(dirpath, fn)
                ent = parse_entity(p)
                if not ent:
                    continue
                entity_count += 1
                rel = p[len(ROOT) + 1:]
                tname = ent["table"]
                if tname not in by_table:
                    problems.append(f"[表不存在] {rel} → @TableName(\"{tname}\") 在 schema.sql 中没有这张表")
                    continue
                dbs = by_table[tname]
                if len(dbs) > 1:
                    problems.append(f"[表重名] {rel} → \"{tname}\" 在多个库出现：{[d for d, _ in dbs]}")
                real_cols = set()
                for _, cols in dbs:
                    real_cols |= set(cols)
                missing = [(c, ln) for c, ln in ent["cols"] if c not in real_cols]
                if missing:
                    detail = ", ".join(f"{c}(行{ln})" for c, ln in missing)
                    problems.append(f"[列不存在] {rel} → 表 \"{tname}\" 缺列：{detail}")

    print(f"\n检查实体数：{entity_count}")
    print(f"发现问题数：{len(problems)}")
    if problems:
        print("-" * 70)
        for pb in problems:
            print("  " + pb)
    else:
        print("\n所有实体的 @TableName / @TableField 均能在 schema.sql 中找到对应表与列。")


if __name__ == "__main__":
    main()
