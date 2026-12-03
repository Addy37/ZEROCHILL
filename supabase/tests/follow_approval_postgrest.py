"""Run against a disposable PostgREST connected to the Beta 43 synthetic SQL fixture."""
import base64
from concurrent.futures import ThreadPoolExecutor
import hashlib
import hmac
import json
import os
import time
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

URL = os.environ["ZEROCHILL_FIXTURE_POSTGREST_URL"].rstrip("/")
SECRET = os.environ["ZEROCHILL_FIXTURE_JWT_SECRET"].encode()
assert urlsplit(URL).hostname in {"127.0.0.1", "localhost"}
assert len(SECRET) >= 32


def member(number):
    return f"43470000-0000-4000-8000-{number:012}"


def token(number):
    def encode(data):
        return base64.urlsafe_b64encode(data).decode().rstrip("=")

    header = encode(b'{"alg":"HS256","typ":"JWT"}')
    claims = encode(json.dumps({
        "role": "authenticated",
        "sub": member(number),
        "session_id": f"43480000-0000-4000-8000-{number:012}",
        "exp": int(time.time()) + 3600,
    }).encode())
    message = f"{header}.{claims}"
    return f"{message}.{encode(hmac.digest(SECRET, message.encode(), hashlib.sha256))}"


def api(number, path, data=None, method=None, expected=200):
    headers = {"Content-Type": "application/json"}
    if number:
        headers["Authorization"] = "Bearer " + token(number)
    request = Request(URL + path, None if data is None else json.dumps(data).encode(), headers, method=method)
    try:
        with urlopen(request, timeout=15) as response:
            body = response.read()
            assert response.status == expected, (path, response.status, body)
    except HTTPError as error:
        body = error.read()
        assert error.code == expected, (path, error.code, body)
    return json.loads(body) if body else None


def rpc(number, name, data, expected=200):
    return api(number, "/rpc/zerochill_" + name, data, expected=expected)


def follow(number, target, expected_event=None, enabled=True):
    return rpc(number, "change_follow", {
        "target": member(target), "enabled": enabled, "expected_event": expected_event,
    })


def manage(number, request_id, accept=True):
    return rpc(number, "manage_follow", {"request_id": request_id, "accept": accept})


def main():
    rpc(None, "follow_inbox", {"after_request": None}, expected=401)
    api(1, "/zerochill_relationship_revision", {"user_id": member(2)}, expected=403)
    api(1, "/zerochill_follow_requests", expected=404)
    rpc(1, "relationship_push_event", {
        "event": member(1), "kind": "follow_request", "claim": True,
    }, expected=403)

    def create_request(index):
        if index % 2:
            return rpc(1, "set_following", {"target": member(2), "enabled": True})
        return follow(1, 2)

    with ThreadPoolExecutor(12) as pool:
        results = list(pool.map(create_request, range(12)))
    assert {result["follow_state"] for result in results} == {"requested"}
    event_ids = {result["relationship_event"] for result in results}
    assert len(event_ids) == 1
    request = next(iter(event_ids))
    assert {row["user_id"] for row in api(1, "/zerochill_relationship_revision")} == {member(1)}
    assert rpc(3, "follow_inbox", {"after_request": None})["requests"] == []
    assert manage(3, request) == {"changed": False}
    assert rpc(2, "follow_inbox", {"after_request": None})["requests"][0]["request_id"] == request

    # Cancellation and approval race on the same request. Neither outcome can
    # leave both a pending request and an edge, or cancel a newly approved edge.
    with ThreadPoolExecutor(2) as pool:
        approved = pool.submit(manage, 2, request)
        canceled = pool.submit(follow, 1, 2, request, False)
        changed = approved.result()["changed"]
        canceled.result()
    state = rpc(1, "member_state", {"target": member(2)})
    assert state["follow_state"] == ("following" if changed else "follow"), state
    assert rpc(2, "follow_inbox", {"after_request": None})["requests"] == []
    if changed:
        assert rpc(2, "remove_follower", {"follower": member(1)}) == {"changed": True}

    request = follow(1, 2)["relationship_event"]
    with ThreadPoolExecutor(2) as pool:
        approved = pool.submit(manage, 2, request)
        blocked = pool.submit(api, 2, "/user_blocks", {"blocked_id": member(1)}, expected=201)
        approved.result()
        blocked.result()
    state = rpc(1, "member_state", {"target": member(2)})
    assert state["blocked"] and not state["following"], state
    assert rpc(2, "follow_inbox", {"after_request": None})["requests"] == []
    rpc(1, "change_follow", {
        "target": member(2), "enabled": True, "expected_event": None,
    }, expected=403)
    assert rpc(1, "public_profile", {"target": member(2)}) is None
    print("PostgREST verified 12 simultaneous duplicate requests, accept/cancel and accept/block races, "
          "legacy RPC behavior, request ownership, RLS, and anonymous RPC denial.")


if __name__ == "__main__":
    main()
