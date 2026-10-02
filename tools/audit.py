"""TJ_Project_Api 综合体检：schema 与实体一致性 + 常见缺陷扫描。"""
import os
import re
import sys

# Windows 控制台默认 GBK，强制 UTF-8 输出，避免中文/符号编码报错
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCHEMA = os.path.join(ROOT, "db", "schema.sql")

MODULES = ["tj-auth", "tj-common", "tj-course", "tj-data", "tj-exam",
           "tj-gateway", "tj-learning", "tj-media", "tj-microservice-sdk"]


def load_schema(path):
    text = open(path, encoding="utf-8").read()
    tables = {}
    current_db = None
    token = re.compile(
        r"USE\s+`([^`]+)`|CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?`([^`]+)`\s*\((.*?)\n\)\s*ENGINE",
        re.IGNORECASE | re.DOTALL)
    sql_issues = []
    for m in token.finditer(text):
        if m.group(1):
            current_db = m.group(1)
            continue
        tname, body = m.group(2), m.group(3)
        cols = {}
        for line in body.splitlines():
            cm = re.match(r"^\s*`([^`]+)`\s+([a-zA-Z]+)", line)
            if cm:
                cols[cm.group(1)] = cm.group(2).lower()
        tables[(current_db, tname)] = cols
    # 全局逗号语法检查：PRIMARY KEY / UNIQUE / KEY 前一行必须逗号结尾
    lines = text.splitlines()
    for i, ln in enumerate(lines):
        if re.match(r"^\s*(PRIMARY KEY|UNIQUE KEY|KEY |CONSTRAINT)", ln):
            prev = lines[i - 1].rstrip()
            if i > 0 and not prev.endswith(",") and not prev.endswith("("):
                sql_issues.append(f"schema.sql 第 {i+1} 行前缺逗号: {prev.strip()[:60]}")
    return tables, sql_issues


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


def iter_java(mods):
    for mod in mods:
        base = os.path.join(ROOT, mod)
        if not os.path.isdir(base):
            continue
        for dp, _, fs in os.walk(base):
            if "target" in dp.split(os.sep):
                continue
            for fn in fs:
                if fn.endswith(".java"):
                    yield os.path.join(dp, fn)


def main():
    tables, sql_issues = load_schema(SCHEMA)
    by_table = {}
    for (db, t), cols in tables.items():
        by_table.setdefault(t, []).append((db, cols))

    sections = {}

    # ---------- A. schema 语法 ----------
    sections["A. schema.sql 语法"] = sql_issues or ["OK"]

    # ---------- B. 实体 ↔ 表 ----------
    b, entity_count = [], 0
    for p in iter_java(MODULES):
        ent = parse_entity(p)
        if not ent:
            continue
        entity_count += 1
        rel = p[len(ROOT) + 1:]
        t = ent["table"]
        if t not in by_table:
            b.append(f"{rel} → @TableName(\"{t}\") 表不存在")
            continue
        real = set()
        for _, cols in by_table[t]:
            real |= set(cols)
        miss = [(c, ln) for c, ln in ent["cols"] if c not in real]
        if miss:
            b.append(f"{rel} → 表 \"{t}\" 缺列: " + ", ".join(f"{c}(行{ln})" for c, ln in miss))
    sections[f"B. 实体↔表（{entity_count} 个实体）"] = b or ["OK"]

    # ---------- C. Swagger 2 残留注解 ----------
    c = []
    for p in iter_java(MODULES):
        for i, ln in enumerate(open(p, encoding="utf-8").read().splitlines(), 1):
            if re.search(r"@ApiModelProperty|@ApiOperation|@ApiParam\b|io\.swagger\.annotations\.(?! )", ln):
                if "io.swagger.v3" in ln:
                    continue
                c.append(f"{p[len(ROOT)+1:]}:{i}: {ln.strip()}")
    sections["C. Swagger 2 残留注解"] = c or ["OK"]

    # ---------- D. 未使用的 @TableName 实体（无 Mapper 且无 Service）----------
    d = []
    for mod in MODULES:
        base = os.path.join(ROOT, mod)
        if not os.path.isdir(base):
            continue
        ents = []
        for p in iter_java([mod]):
            if os.sep + "Entity" + os.sep in p or os.sep + "entity" + os.sep in p:
                if parse_entity(p):
                    ents.append(p)
        if not ents:
            continue
        allsrc = "\n".join(open(p, encoding="utf-8").read() for p in iter_java([mod]))
        for p in ents:
            cls = os.path.basename(p)[:-5]
            # 除声明文件外是否被引用
            refs = len(re.findall(r"\b" + re.escape(cls) + r"\b", allsrc))
            if refs <= 3:
                d.append(f"{p[len(ROOT)+1:]} → 类 {cls} 几乎无引用（{refs} 次）")
    sections["D. 疑似孤立实体"] = d or ["OK"]

    # ---------- 输出 ----------
    total = 0
    for title, items in sections.items():
        print("=" * 72)
        print(title)
        print("=" * 72)
        for it in items:
            print("  " + it)
            if it != "OK":
                total += 1
        print()
    print(f"### 合计待处理项：{total}")


if __name__ == "__main__":
    main()
