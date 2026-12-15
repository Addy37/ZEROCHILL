#!/usr/bin/env python3
"""Call the pinned Maestro MCP server over stdio with the Python standard library."""

import argparse
import base64
import itertools
import json
import os
from pathlib import Path
import subprocess
import sys


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tool", nargs="?", help="Omit to enumerate MCP tools")
    parser.add_argument("arguments", nargs="?", default="{}", type=json.loads)
    parser.add_argument("--image", type=Path, help="Write returned image bytes to a file")
    args = parser.parse_args()

    env = {**os.environ, "MAESTRO_CLI_NO_ANALYTICS": "true",
           "MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED": "true"}
    server = subprocess.Popen(
        [env.get("MAESTRO", "maestro"), "mcp", "--no-viewer", "--working-dir", os.getcwd()],
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, env=env,
    )
    ids = itertools.count(1)

    def send(method, params, notification=False):
        message = {"jsonrpc": "2.0", "method": method, "params": params}
        if not notification:
            message["id"] = next(ids)
        server.stdin.write(json.dumps(message) + "\n")
        server.stdin.flush()
        if notification:
            return None
        for line in server.stdout:
            reply = json.loads(line)
            if reply.get("id") == message["id"]:
                if "error" in reply:
                    raise RuntimeError(reply["error"])
                return reply["result"]
        raise RuntimeError(f"Maestro MCP exited while handling {method}")

    try:
        send("initialize", {"protocolVersion": "2024-11-05", "capabilities": {},
                            "clientInfo": {"name": "zerochill-toolkit", "version": "1.0"}})
        send("notifications/initialized", {}, notification=True)
        if args.tool is None:
            print(json.dumps(send("tools/list", {}), indent=2))
            return
        result = send("tools/call", {"name": args.tool, "arguments": args.arguments})
        for item in result.get("content", []):
            if item["type"] == "image" and args.image:
                args.image.write_bytes(base64.b64decode(item.pop("data"), validate=True))
        print(json.dumps(result, indent=2))
        if result.get("isError"):
            for item in result.get("content", []):
                if item["type"] == "text":
                    print(item["text"], file=sys.stderr)
            raise SystemExit(1)
    finally:
        server.stdin.close()
        try:
            server.wait(timeout=5)
        except subprocess.TimeoutExpired:
            server.kill()
            server.wait()


if __name__ == "__main__":
    main()
