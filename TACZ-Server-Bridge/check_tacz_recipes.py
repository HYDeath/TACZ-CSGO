#!/usr/bin/env python3
"""Audit TACZ gunpack recipes for missing outputs and duplicate ingredients.

Usage:
  python check_tacz_recipes.py <gunpack-root> [<gunpack-root> ...]

The script scans data/<namespace>/index/{guns,attachments} and recipes/**/*.json.
It reports:
  - attachments and guns with no workbench recipe result
  - recipes where the same material/tag/proxy ingredient is split into multiple rows
  - recipe JSON files whose result id does not match their logical recipe file id
"""
from __future__ import annotations

import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path
from typing import Any, Optional, Tuple

HASH_SUFFIX = re.compile(r"-[0-9a-fA-F]{12}$")
WORKBENCH_TYPE = "tacz:gun_smith_table_crafting"


def strip_jsonc(text: str) -> str:
    out: list[str] = []
    in_string = False
    quote = ""
    escaped = False
    i = 0
    while i < len(text):
        ch = text[i]
        nxt = text[i + 1] if i + 1 < len(text) else ""
        if in_string:
            out.append(ch)
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == quote:
                in_string = False
        elif ch in {'"', "'"}:
            in_string = True
            quote = ch
            out.append(ch)
        elif ch == "/" and nxt == "/":
            while i < len(text) and text[i] != "\n":
                i += 1
            out.append("\n")
            continue
        elif ch == "/" and nxt == "*":
            i += 2
            while i + 1 < len(text) and not (text[i] == "*" and text[i + 1] == "/"):
                i += 1
            i += 1
        else:
            out.append(ch)
        i += 1
    return re.sub(r",(\s*[}\]])", r"\1", "".join(out))


def read_json(path: Path) -> Any:
    try:
        raw = path.read_text(encoding="utf-8-sig")
    except UnicodeDecodeError:
        raw = path.read_text(encoding="utf-8", errors="replace")
    try:
        return json.loads(raw)
    except json.JSONDecodeError:
        try:
            return json.loads(strip_jsonc(raw))
        except json.JSONDecodeError:
            return None


def canonical_path(value: str) -> str:
    return HASH_SUFFIX.sub("", value.strip().lower())


def canonical_id(value: str, namespace: str) -> str:
    raw = str(value or "").strip().lower()
    if not raw:
        return ""
    if ":" not in raw:
        raw = f"{namespace}:{raw}"
    ns, item = raw.split(":", 1)
    return f"{ns}:{canonical_path(item)}"


def locate(path: Path) -> Optional[Tuple[str, str, str]]:
    parts = path.as_posix().split("/")
    for i in range(len(parts) - 3):
        if parts[i] != "data":
            continue
        namespace = parts[i + 1]
        tail = parts[i + 2 :]
        if len(tail) >= 3 and tail[0] == "index" and tail[1] in {"guns", "attachments"}:
            return namespace, f"index/{tail[1]}", "/".join(tail[2:])[:-5]
        if len(tail) >= 2 and tail[0] in {"recipe", "recipes"}:
            return namespace, "recipes", "/".join(tail[1:])[:-5]
    return None


def ingredient_key(material: dict[str, Any], namespace: str) -> str:
    item = material.get("item")
    if not isinstance(item, dict):
        return "<invalid>"
    if item.get("type") == "tacz:partial_nbt":
        nbt = item.get("nbt") if isinstance(item.get("nbt"), dict) else {}
        if "GunId" in nbt:
            return f"proxy:GUN:{canonical_id(str(nbt['GunId']), namespace)}"
        if "AttachmentId" in nbt:
            return f"proxy:ATTACHMENT:{canonical_id(str(nbt['AttachmentId']), namespace)}"
    if "item" in item:
        return f"item:{canonical_id(str(item['item']), namespace)}"
    if "tag" in item:
        return f"tag:{canonical_id(str(item['tag']), namespace)}"
    return "<unsupported>"


def result_id(recipe: dict[str, Any], namespace: str) -> Tuple[str, str]:
    result = recipe.get("result") if isinstance(recipe.get("result"), dict) else {}
    return str(result.get("type", "")).upper(), canonical_id(str(result.get("id", "")), namespace)


def main(argv: list[str]) -> int:
    if not argv:
        print(__doc__.strip(), file=sys.stderr)
        return 2

    roots = [Path(arg).resolve() for arg in argv]
    json_files = []
    for root in roots:
        json_files.extend(sorted(root.rglob("*.json")))

    guns: set[str] = set()
    attachments: set[str] = set()
    recipe_outputs: dict[str, set[str]] = defaultdict(set)
    duplicate_rows: list[tuple[str, str, int]] = []
    mismatched_recipe_ids: list[tuple[str, str, str]] = []
    invalid_json: list[str] = []
    attachment_inventory: dict[str, dict[str, str]] = {}

    for path in json_files:
        located = locate(path)
        if located is None:
            continue
        namespace, section, resource_path = located
        logical_id = canonical_id(resource_path, namespace)
        data = read_json(path)
        if data is None:
            invalid_json.append(str(path))
            continue

        if section == "index/guns":
            if not data.get("hidden", False):
                guns.add(logical_id)
            continue
        if section == "index/attachments":
            if not data.get("hidden", False):
                attachments.add(logical_id)
                attachment_inventory[logical_id] = {
                    "path": str(path),
                    "display": str(data.get("display", "")),
                    "data": str(data.get("data", "")),
                }
            continue
        if section != "recipes" or data.get("type") != WORKBENCH_TYPE:
            continue

        rtype, rid = result_id(data, namespace)
        if rtype and rid:
            recipe_outputs[rtype].add(rid)
            expected_tail = logical_id.split(":", 1)[1].split("/", 1)[-1]
            actual_tail = rid.split(":", 1)[1]
            if not (actual_tail == expected_tail
                    or actual_tail.endswith("_" + expected_tail)
                    or expected_tail.endswith("_" + actual_tail)
                    or actual_tail.endswith(expected_tail)
                    or expected_tail.endswith(actual_tail)):
                if rtype in {"GUN", "ATTACHMENT"}:
                    mismatched_recipe_ids.append((str(path), logical_id, rid))

        counts: Counter[str] = Counter()
        for material in data.get("materials", []):
            if isinstance(material, dict):
                counts[ingredient_key(material, namespace)] += 1
        for key, count in counts.items():
            if count > 1:
                duplicate_rows.append((str(path), key, count))

    missing_attachments = sorted(attachments - recipe_outputs.get("ATTACHMENT", set()))
    missing_guns = sorted(guns - recipe_outputs.get("GUN", set()))

    print(f"Scanned JSON files: {len(json_files)}")
    print(f"Gun indexes: {len(guns)} | Attachment indexes: {len(attachments)}")
    print(f"Recipe outputs: guns={len(recipe_outputs.get('GUN', set()))}, attachments={len(recipe_outputs.get('ATTACHMENT', set()))}, ammo={len(recipe_outputs.get('AMMO', set()))}")

    def section(title: str, rows: list[Any]) -> None:
        print(f"\n## {title} ({len(rows)})")
        for row in rows:
            if isinstance(row, tuple):
                print(" - " + " | ".join(map(str, row)))
            else:
                print(f" - {row}")

    attachment_rows = []
    attachment_outputs = recipe_outputs.get("ATTACHMENT", set())
    for attachment_id in sorted(attachments):
        info = attachment_inventory.get(attachment_id, {})
        status = "recipe-ok" if attachment_id in attachment_outputs else "missing-recipe"
        attachment_rows.append((attachment_id, status, info.get("display", ""), info.get("data", ""), info.get("path", "")))

    section("Attachment inventory", attachment_rows)
    section("Missing attachment recipes", missing_attachments)
    section("Missing gun recipes", missing_guns)
    section("Duplicate ingredient rows", duplicate_rows)
    section("Recipe file/result mismatches", mismatched_recipe_ids)
    section("Invalid JSON", invalid_json)

    return 1 if missing_attachments or duplicate_rows or invalid_json else 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
