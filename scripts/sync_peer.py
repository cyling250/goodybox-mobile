# -*- coding: utf-8 -*-
"""
创建时间：2026-12-12 01:30
用途：移动端 M3 验收的「第二客户端」——直连 goodybox-sync-server 的对拍脚本。
      可注册/登录、全量拉取、按 uuid 推送条目（模拟桌面端写入），供模拟器 UI 流程比对。
依赖：仅标准库（urllib）；服务器默认本机 18080（H2 实例）。
用法：python scripts/sync_peer.py <command> [options]
  register --user <名> --pass <密码> --invite goodybox
  login    --user <名> --pass <密码>
  pull     --token <token> [--cursor 0]
  push     --token <token> --uuid <8hex> --date 2026-12-12 --text "内容" [--time 15:00] [--done] [--remind 15] [--deleted]
  wait     --token <token> --cursor <游标>
"""
import argparse
import json
import sys
import urllib.request

BASE = "http://127.0.0.1:18080/api/v1"


def post(path, body, token=None):
    req = urllib.request.Request(
        BASE + path,
        data=json.dumps(body).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode("utf-8"))


def get(path, token=None):
    req = urllib.request.Request(BASE + path, method="GET")
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(req, timeout=40) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode("utf-8"))


def main():
    parser = argparse.ArgumentParser(description="GoodyBox 同步对拍第二客户端")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_reg = sub.add_parser("register")
    p_reg.add_argument("--user", required=True)
    p_reg.add_argument("--pass", dest="password", required=True)
    p_reg.add_argument("--invite", default="goodybox")
    p_reg.add_argument("--device", default="peer-script")

    p_login = sub.add_parser("login")
    p_login.add_argument("--user", required=True)
    p_login.add_argument("--pass", dest="password", required=True)
    p_login.add_argument("--device", default="peer-script")

    p_pull = sub.add_parser("pull")
    p_pull.add_argument("--token", required=True)
    p_pull.add_argument("--cursor", type=int, default=0)

    p_push = sub.add_parser("push")
    p_push.add_argument("--token", required=True)
    p_push.add_argument("--uuid", required=True)
    p_push.add_argument("--date", required=True)
    p_push.add_argument("--text", required=True)
    p_push.add_argument("--time", default="")
    p_push.add_argument("--done", action="store_true")
    p_push.add_argument("--remind", type=int, default=15)
    p_push.add_argument("--deleted", action="store_true")

    p_wait = sub.add_parser("wait")
    p_wait.add_argument("--token", required=True)
    p_wait.add_argument("--cursor", type=int, required=True)

    args = parser.parse_args()

    if args.cmd == "register":
        code, body = post("/auth/register", {
            "username": args.user, "password": args.password,
            "invite": args.invite, "deviceName": args.device,
        })
    elif args.cmd == "login":
        code, body = post("/auth/login", {
            "username": args.user, "password": args.password, "deviceName": args.device,
        })
    elif args.cmd == "pull":
        code, body = get(f"/sync/pull?cursor={args.cursor}", token=args.token)
    elif args.cmd == "push":
        now_ms = int(__import__("time").time() * 1000)
        code, body = post("/sync/push", {"items": [{
            "uuid": args.uuid, "type": "todo", "date": args.date,
            "title": args.text, "desc": "", "text": args.text,
            "done": args.done, "time": args.time,
            "remindMinutes": args.remind, "deleted": args.deleted,
            "updated_at": now_ms,
        }]}, token=args.token)
    elif args.cmd == "wait":
        code, body = get(f"/sync/wait?cursor={args.cursor}", token=args.token)

    print(f"HTTP {code}")
    print(json.dumps(body, ensure_ascii=False, indent=2))
    sys.exit(0 if 200 <= code < 300 else 1)


if __name__ == "__main__":
    try:
        main()
    except Exception as e:  # noqa: BLE001 — 保留现场便于联调
        print(f"ERROR: {e}", file=sys.stderr)
        sys.exit(2)
