# -*- coding: utf-8 -*-
# 创建时间：2026-12-12 02:00
# 用途：401 失效链路验收辅助——列出 mobiletest 各设备，吊销指定设备（模拟"服务端踢出"）
# 依赖：仅标准库；配合 sync_peer.py 使用
import json
import sys
import urllib.request

BASE = "http://127.0.0.1:18080/api/v1"

def req(method, path, token=None):
    r = urllib.request.Request(BASE + path, method=method)
    if token:
        r.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(r, timeout=30) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read().decode("utf-8"))
        except Exception:
            return e.code, {}

if __name__ == "__main__":
    action = sys.argv[1] if len(sys.argv) > 1 else "list"
    token = sys.argv[2]
    if action == "list":
        code, body = req("GET", "/devices", token)
        print(f"HTTP {code}")
        for d in body.get("devices", []):
            print(f"  id={d.get('id')}  name={d.get('name')}  lastSeen={d.get('lastSeen')}")
    elif action == "revoke":
        dev_id = sys.argv[3]
        code, body = req("DELETE", f"/devices/{dev_id}", token)
        print(f"HTTP {code} {body}")
