#!/usr/bin/env python3
"""Génère la collection Postman (v2.1) à partir de docs/openapi.json.

    python ops/openapi_to_postman.py            # écrit docs/yougc.postman_collection.json

Une requête par opération, un dossier par tag, un corps d'exemple tiré du schéma. Variables de collection :
baseUrl, accessToken, refreshToken. La requête « auth / login » enregistre elle-même les jetons.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SPEC = ROOT / "docs" / "openapi.json"
OUT = ROOT / "docs" / "yougc.postman_collection.json"


def deref(spec, ref):
    node = spec
    for part in ref.lstrip("#/").split("/"):
        node = node[part]
    return node


def example(spec, schema, depth=0):
    """Valeur d'exemple minimale mais valide pour un schéma OpenAPI."""
    if schema is None or depth > 6:
        return None
    if "$ref" in schema:
        return example(spec, deref(spec, schema["$ref"]), depth + 1)
    if "example" in schema:
        return schema["example"]
    if "enum" in schema:
        return schema["enum"][0]
    for key in ("allOf", "oneOf", "anyOf"):
        if key in schema:
            return example(spec, schema[key][0], depth + 1)
    kind = schema.get("type")
    fmt = schema.get("format")
    if kind == "object" or "properties" in schema:
        return {name: example(spec, sub, depth + 1) for name, sub in schema.get("properties", {}).items()}
    if kind == "array":
        return [example(spec, schema.get("items"), depth + 1)]
    if kind == "string":
        return {"uuid": "00000000-0000-0000-0000-000000000000", "date": "2026-12-31",
                "date-time": "2026-12-31T10:00:00Z", "email": "user@example.com"}.get(fmt, "string")
    if kind == "integer":
        return schema.get("minimum", 1)
    if kind == "number":
        return schema.get("minimum", 1.0)
    if kind == "boolean":
        return False
    return None


def build(spec):
    folders = {}
    for path, operations in spec["paths"].items():
        for method, op in operations.items():
            if method not in ("get", "post", "put", "patch", "delete"):
                continue
            tag = (op.get("tags") or ["divers"])[0]
            url_path = re.sub(r"\{(\w+)}", r":\1", path)
            query = [{"key": p["name"], "value": str(example(spec, p.get("schema")) or ""), "disabled": not p.get("required")}
                     for p in op.get("parameters", []) if p["in"] == "query"]
            variables = [{"key": p["name"], "value": str(example(spec, p.get("schema")) or "")}
                         for p in op.get("parameters", []) if p["in"] == "path"]
            headers = []
            request = {
                "method": method.upper(),
                "header": headers,
                "url": {"raw": "{{baseUrl}}" + url_path, "host": ["{{baseUrl}}"],
                "path": url_path.strip("/").split("/"), "query": query, "variable": variables},
                "description": op.get("description") or op.get("summary") or "",
            }
            if path.startswith("/api/v1/auth/") or path == "/api/v1/health" or "security" in op and not op["security"]:
                request["auth"] = {"type": "noauth"}
            content = (op.get("requestBody") or {}).get("content", {})
            if "application/json" in content:
                headers.append({"key": "Content-Type", "value": "application/json"})
                body = example(spec, content["application/json"].get("schema"))
                request["body"] = {"mode": "raw", "raw": json.dumps(body, indent=2, ensure_ascii=False),
                                   "options": {"raw": {"language": "json"}}}
            item = {"name": f"{method.upper()} {path}" if not op.get("summary") else f"{op['summary']} ({method.upper()} {path})",
                    "request": request}
            if path == "/api/v1/auth/login" and method == "post":
                item["event"] = [{"listen": "test", "script": {"type": "text/javascript", "exec": [
                    "const body = pm.response.json();",
                    "if (body.accessToken) { pm.collectionVariables.set('accessToken', body.accessToken); }",
                    "if (body.refreshToken) { pm.collectionVariables.set('refreshToken', body.refreshToken); }"]}}]
            folders.setdefault(tag, []).append(item)
    return [{"name": tag, "item": sorted(items, key=lambda i: i["name"])} for tag, items in sorted(folders.items())]


def main():
    spec = json.loads(SPEC.read_text(encoding="utf-8"))
    collection = {
        "info": {"name": "YouGC API", "description": "Générée depuis docs/openapi.json (ops/openapi_to_postman.py). "
                 "Exécuter « auth / login » d'abord : le jeton d'accès est enregistré dans la variable accessToken.",
                 "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"},
        "auth": {"type": "bearer", "bearer": [{"key": "token", "value": "{{accessToken}}", "type": "string"}]},
        "variable": [{"key": "baseUrl", "value": "http://localhost:8080"}, {"key": "accessToken", "value": ""},
                     {"key": "refreshToken", "value": ""}],
        "item": build(spec),
    }
    OUT.write_text(json.dumps(collection, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    count = sum(len(f["item"]) for f in collection["item"])
    print(f"{OUT.relative_to(ROOT)} : {count} requêtes, {len(collection['item'])} dossiers")


if __name__ == "__main__":
    sys.exit(main())
